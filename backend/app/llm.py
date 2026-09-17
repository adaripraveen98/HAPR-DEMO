from __future__ import annotations

import json
import logging
import re
import time
from typing import Any

from openai import APIStatusError, OpenAI, RateLimitError

from .budget import BudgetExceeded, RateLimitExceeded, job_budgets
from .config import settings
from .schemas import LocalFixResult

logger = logging.getLogger(__name__)

# OpenAI list pricing (USD / 1M tokens) — used only when provider=openai.
_OPENAI_INPUT_PER_M = 0.15
_OPENAI_OUTPUT_PER_M = 0.60


def clean_json_response(content: str) -> str:
    content = content.strip()
    if content.startswith("```json"):
        content = content[7:]
    elif content.startswith("```"):
        content = content[3:]
    if content.endswith("```"):
        content = content[:-3]
    return content.strip()


def strip_reasoning(raw_response: str) -> str:
    return re.sub(r"<think>.*?</think>", "", raw_response, flags=re.DOTALL).strip()


def build_system_prompt() -> str:
    return (
        "You are a helpful software engineering assistant specializing in Automated Program Repair across multiple programming languages "
        "(Java, JavaScript, Python, TypeScript, C#, Go, Rust, C, C++).\n"
        "Analyze the provided buggy code, programming language, and optionally the error message/intent.\n"
        "Follow language-specific idiomatic conventions:\n"
        "- JavaScript/TypeScript: Handle undefined/null gracefully, maintain immutability and modern ES6+/TS syntax.\n"
        "- Python: Use pythonic guards, handle empty lists/dicts and division edge cases.\n"
        "- C#: Use null-coalescing or pattern matching guards, ensure type safety.\n"
        "- Go: Return idiomatic error tuples (value, err), handle nil pointers/maps/slices.\n"
        "- Rust: Use pattern matching on Option/Result without unsafe unwraps.\n"
        "- C/C++: Guard against null pointers, boundary overflows, and resource leaks.\n"
        "Propose a correct, functional version of the code and provide a root-cause explanation.\n"
        "You MUST respond with a single valid JSON object. Do not include any explanations outside the JSON.\n"
        "The JSON object must have EXACTLY the following keys:\n"
        "1. 'summary': (string) A concise explanation of the bug and the proposed fix.\n"
        "2. 'rootCause': (string) The underlying reason why the code is failing.\n"
        "3. 'fixedCode': (string) The complete corrected source code. Do not include markdown block tick wrappers.\n"
        "4. 'changes': (list of strings) List of changes made to fix the code.\n"
        "5. 'confidence': (string) One of 'low', 'medium', or 'high'.\n"
        "6. 'warnings': (list of strings) List of potential warnings or side-effects.\n"
    )


def build_user_prompt(code: str, language: str, error_message: str | None, intent: str | None) -> str:
    lang_norm = (language or "auto").strip().lower()
    prompt = f"Programming Language: {lang_norm}\n\nBuggy Code:\n```\n{code}\n```\n\n"
    if error_message:
        prompt += f"Error Message / Failure Output:\n```\n{error_message}\n```\n\n"
    if intent:
        prompt += f"Developer Intent / Requirement:\n{intent}\n\n"
    return prompt


def estimate_openai_cost_usd(prompt_tokens: int, completion_tokens: int) -> float:
    return (prompt_tokens * _OPENAI_INPUT_PER_M + completion_tokens * _OPENAI_OUTPUT_PER_M) / 1_000_000.0


def _call_openai_compatible_chat(
    *,
    provider: str,
    api_key: str | None,
    base_url: str,
    model: str,
    system_prompt: str,
    user_prompt: str,
    job_id: str | None,
    cost_usd_fn,
    max_retries: int | None = None,
    max_tokens: int | None = None,
) -> tuple[str, dict[str, Any]]:
    if not api_key:
        raise RuntimeError(
            f"ACTIVE_LLM_PROVIDER={provider} but API key is not set "
            f"(export {provider.upper()}_API_KEY or flip ACTIVE_LLM_PROVIDER=ollama)."
        )

    client = OpenAI(api_key=api_key, base_url=base_url.rstrip("/"))
    messages = [
        {"role": "system", "content": system_prompt},
        {"role": "user", "content": user_prompt},
    ]
    retries = max_retries if max_retries is not None else 1
    last_err: Exception | None = None

    for attempt in range(retries):
        try:
            request_kwargs: dict[str, Any] = {
                "model": model,
                "messages": messages,
                "response_format": {"type": "json_object"},
                "temperature": 0.0,
            }
            if max_tokens is not None:
                request_kwargs["max_tokens"] = max_tokens
            response = client.chat.completions.create(**request_kwargs)
            raw_content = response.choices[0].message.content or ""
            usage = response.usage
            prompt_tokens = int(getattr(usage, "prompt_tokens", 0) or 0)
            completion_tokens = int(getattr(usage, "completion_tokens", 0) or 0)
            total_tokens = int(getattr(usage, "total_tokens", 0) or 0)
            meta = {
                "provider": provider,
                "model": model,
                "prompt_tokens": prompt_tokens,
                "completion_tokens": completion_tokens,
                "total_tokens": total_tokens,
                "cost_usd": float(cost_usd_fn(prompt_tokens, completion_tokens)),
            }
            return raw_content, meta
        except RateLimitError as err:
            last_err = err
            if attempt >= retries - 1:
                raise RateLimitExceeded(
                    job_id,
                    provider,
                    f"{provider} rate limit exceeded after {retries} attempts: {err}",
                ) from err
            wait_s = min(60.0, 12.0 * (attempt + 1))
            logger.warning(
                "%s rate limited (attempt %d/%d); sleeping %.0fs",
                provider,
                attempt + 1,
                retries,
                wait_s,
            )
            time.sleep(wait_s)
        except APIStatusError as err:
            if err.status_code == 402:
                if provider == "cerebras":
                    raise RuntimeError(
                        f"{provider} billing/quota required for model '{model}'. "
                        f"Visit cloud.cerebras.ai billing, or set CEREBRAS_MODEL to a model "
                        f"listed at GET /v1/models. Details: {err}"
                    ) from err
                if provider == "groq":
                    raise RuntimeError(
                        f"{provider} billing/quota required for model '{model}'. "
                        f"Ensure your GROQ_API_KEY has access to the model and billing is enabled. Details: {err}"
                    ) from err
                raise
            if err.status_code == 404:
                if provider == "cerebras":
                    raise RuntimeError(
                        f"{provider} model '{model}' not found or not enabled on your account. "
                        f"qwen-3-32b was deprecated Feb 2026 — update CEREBRAS_MODEL in .env "
                        f"(list models: curl https://api.cerebras.ai/v1/models). Details: {err}"
                    ) from err
                if provider == "groq":
                    raise RuntimeError(
                        f"{provider} model '{model}' not found or not enabled on your account. "
                        f"Update GROQ_MODEL / GROQ_REASONING_MODEL or set GROQ_ACTIVE_MODEL in backend/.env to a model you have access to. "
                        f"(Check available models in your Groq account.) Details: {err}"
                    ) from err
                if provider == "openai":
                    raise RuntimeError(
                        f"{provider} model '{model}' not found or not enabled on your account. "
                        f"Update OPENAI_MODEL in .env or use a model available to your OpenAI key. Details: {err}"
                    ) from err
                raise
            if err.status_code == 429:
                last_err = err
                if attempt >= retries - 1:
                    raise RateLimitExceeded(
                        job_id,
                        provider,
                        f"{provider} HTTP 429 after {retries} attempts: {err}",
                    ) from err
                wait_s = min(60.0, 12.0 * (attempt + 1))
                logger.warning(
                    "%s HTTP 429 (attempt %d/%d); sleeping %.0fs",
                    provider,
                    attempt + 1,
                    retries,
                    wait_s,
                )
                time.sleep(wait_s)
                continue
            raise

    raise RateLimitExceeded(job_id, provider, f"{provider} failed: {last_err}")


def _call_cerebras(system_prompt: str, user_prompt: str, job_id: str | None) -> tuple[str, dict[str, Any]]:
    def cost_fn(_p: int, _c: int) -> float:
        return settings.cerebras_virtual_cost_per_call

    return _call_openai_compatible_chat(
        provider="cerebras",
        api_key=settings.cerebras_api_key,
        base_url=settings.cerebras_base_url,
        model=settings.cerebras_model,
        system_prompt=system_prompt,
        user_prompt=user_prompt,
        job_id=job_id,
        cost_usd_fn=cost_fn,
        max_retries=settings.cerebras_max_retries,
    )


def _call_groq(system_prompt: str, user_prompt: str, job_id: str | None) -> tuple[str, dict[str, Any]]:
    active_model = settings.groq_active_model_name
    max_tokens = settings.groq_reasoning_max_tokens if settings.groq_active_model.strip().lower() == "reasoning" else settings.groq_standard_max_tokens
    return _call_openai_compatible_chat(
        provider="groq",
        api_key=settings.groq_api_key,
        base_url=settings.groq_base_url,
        model=active_model,
        system_prompt=system_prompt,
        user_prompt=user_prompt,
        job_id=job_id,
        cost_usd_fn=lambda _p, _c: 0.0,
        max_retries=settings.groq_max_retries,
        max_tokens=max_tokens,
    )


def _call_openai(system_prompt: str, user_prompt: str, job_id: str | None) -> tuple[str, dict[str, Any]]:
    return _call_openai_compatible_chat(
        provider="openai",
        api_key=settings.openai_api_key,
        base_url=settings.openai_base_url,
        model=settings.openai_model,
        system_prompt=system_prompt,
        user_prompt=user_prompt,
        job_id=job_id,
        cost_usd_fn=estimate_openai_cost_usd,
        max_retries=3,
    )


def _call_ollama(system_prompt: str, user_prompt: str) -> tuple[str, dict[str, Any]]:
    import httpx

    url = f"{settings.ollama_base_url.rstrip('/')}/api/chat"
    payload = {
        "model": settings.ollama_model,
        "messages": [
            {"role": "system", "content": system_prompt},
            {"role": "user", "content": user_prompt},
        ],
        "stream": False,
        "options": {"temperature": 0.0},
    }
    with httpx.Client(timeout=180.0) as client:
        response = client.post(url, json=payload)
        response.raise_for_status()
        data = response.json()
    raw_content = data["message"]["content"]
    return raw_content, {
        "provider": "ollama",
        "model": settings.ollama_model,
        "prompt_tokens": 0,
        "completion_tokens": 0,
        "total_tokens": 0,
        "cost_usd": 0.0,
    }


def call_llm(
    code: str,
    language: str,
    error_message: str | None = None,
    intent: str | None = None,
    job_id: str | None = None,
    max_cost_usd: float | None = None,
) -> LocalFixResult:
    system_prompt = build_system_prompt()
    user_prompt = build_user_prompt(code, language, error_message, intent)

    job_budgets.ensure_within_budget(job_id, max_cost_usd)

    if settings.uses_groq_primary():
        logger.info(
            "Tier-1 provider=groq model=%s job=%s",
            settings.groq_active_model_name,
            job_id or "-",
        )
        raw_content, meta = _call_groq(system_prompt, user_prompt, job_id)
    elif settings.uses_cerebras_primary():
        logger.info(
            "Tier-1 provider=cerebras model=%s job=%s",
            settings.cerebras_model,
            job_id or "-",
        )
        raw_content, meta = _call_cerebras(system_prompt, user_prompt, job_id)
    elif settings.uses_openai_primary():
        logger.info(
            "Tier-1 provider=openai model=%s job=%s",
            settings.openai_model,
            job_id or "-",
        )
        raw_content, meta = _call_openai(system_prompt, user_prompt, job_id)
    else:
        logger.info(
            "Tier-1 provider=ollama model=%s job=%s",
            settings.ollama_model,
            job_id or "-",
        )
        try:
            raw_content, meta = _call_ollama(system_prompt, user_prompt)
        except Exception as ollama_err:
            if settings.enable_openai_fallback and settings.openai_api_key:
                logger.warning("Ollama failed (%s); using enable_openai_fallback", ollama_err)
                raw_content, meta = _call_openai(system_prompt, user_prompt, job_id)
            else:
                raise

    if settings.uses_groq_primary() and settings.groq_active_model.strip().lower() == "reasoning":
        raw_content = strip_reasoning(raw_content)

    cleaned = clean_json_response(raw_content)
    parsed = json.loads(cleaned)

    cost = float(meta.get("cost_usd") or 0.0)
    job_budgets.charge(job_id, cost, max_cost_usd)

    warnings = list(parsed.get("warnings", []))
    warnings.append(f"llm_provider={meta['provider']} model={meta['model']}")

    return LocalFixResult(
        summary=str(parsed.get("summary", "Code updated successfully.")),
        rootCause=str(parsed.get("rootCause", "Undetermined local issue.")),
        fixedCode=str(parsed.get("fixedCode", code)),
        changes=list(parsed.get("changes", ["Applied LLM suggested patch."])),
        confidence=str(parsed.get("confidence", "medium")),
        warnings=warnings,
        provider=str(meta["provider"]),
        model=str(meta["model"]),
        cost_usd=cost,
        prompt_tokens=int(meta.get("prompt_tokens") or 0),
        completion_tokens=int(meta.get("completion_tokens") or 0),
        total_tokens=int(meta.get("total_tokens") or 0),
    )

