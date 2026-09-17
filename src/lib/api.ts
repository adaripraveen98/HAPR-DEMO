const TOKEN_KEY = "hapr_access_token";
const USER_KEY = "hapr_user";

export function normalizeApiBase(raw?: string | null): string {
  const candidate = (raw ?? "").trim();
  if (!candidate) return "http://127.0.0.1:8081";

  const cleaned = candidate.replace(/\/+$/, "");
  try {
    return new URL(cleaned).origin;
  } catch {
    // Some local setups provide a bare host or an old URL that includes a path.
    const hostCandidate = cleaned.replace(/^https?:\/\//i, "").replace(/\/.*$/, "");
    if (/^(localhost|127\.0\.0\.1|\[::1\])(?::\d+)?$/i.test(hostCandidate)) {
      return `http://${hostCandidate}`;
    }
    return "http://127.0.0.1:8081";
  }
}

export function apiBase(): string {
  return normalizeApiBase(import.meta.env.VITE_HAPR_API_URL);
}

export function apiUrl(path: string): string {
  const safePath = path.startsWith("/") ? path : `/${path}`;
  return new URL(safePath, `${apiBase()}/`).toString();
}

export type AuthUser = {
  id: string;
  email: string;
  role: string;
  is_active: boolean;
};

export type TokenResponse = {
  access_token: string;
  token_type: string;
  user: AuthUser;
};

export type RepairSubmission = {
  project_name?: string;
  project_path?: string;
  project_zip_name?: string;
  bug_description?: string;
  failing_tests: string[];
  population_size: number;
  max_generations: number;
  llm_strategy: string;
  max_cost_usd: number;
  language?: string;
};

export type RepairJobCreated = {
  job_id: string;
  status: string;
  project_id: string;
  bug_id: string;
};

export type SseEvent = {
  event: string;
  sequence?: number;
  generation?: number | null;
  payload?: Record<string, unknown>;
};

export function getToken(): string | null {
  if (typeof window === "undefined") return null;
  return localStorage.getItem(TOKEN_KEY);
}

export function getStoredUser(): AuthUser | null {
  if (typeof window === "undefined") return null;
  const raw = localStorage.getItem(USER_KEY);
  if (!raw) return null;
  try {
    return JSON.parse(raw) as AuthUser;
  } catch {
    return null;
  }
}

export function setSession(token: string, user: AuthUser): void {
  localStorage.setItem(TOKEN_KEY, token);
  localStorage.setItem(USER_KEY, JSON.stringify(user));
}

export function clearSession(): void {
  localStorage.removeItem(TOKEN_KEY);
  localStorage.removeItem(USER_KEY);
}

async function parseError(response: Response): Promise<string> {
  const text = await response.text().catch(() => "");
  try {
    const json = JSON.parse(text) as { detail?: string };
    if (typeof json.detail === "string") return json.detail;
  } catch {
    /* ignore */
  }
  return text || `Request failed (${response.status})`;
}

export async function apiFetch(path: string, init: RequestInit = {}): Promise<Response> {
  const headers = new Headers(init.headers);
  const token = getToken();
  if (token) headers.set("Authorization", `Bearer ${token}`);
  if (init.body && !(init.body instanceof FormData) && !headers.has("Content-Type")) {
    headers.set("Content-Type", "application/json");
  }
  return fetch(apiUrl(path), { ...init, headers });
}

export async function login(email: string, password: string): Promise<TokenResponse> {
  const response = await fetch(apiUrl("/api/v1/auth/login"), {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ email, password }),
  });
  if (!response.ok) throw new Error(await parseError(response));
  const data = (await response.json()) as TokenResponse;
  setSession(data.access_token, data.user);
  return data;
}

export async function register(email: string, password: string): Promise<TokenResponse> {
  const response = await fetch(apiUrl("/api/v1/auth/register"), {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ email, password }),
  });
  if (!response.ok) throw new Error(await parseError(response));
  const data = (await response.json()) as TokenResponse;
  setSession(data.access_token, data.user);
  return data;
}

export async function fetchMe(): Promise<AuthUser> {
  const response = await apiFetch("/api/v1/auth/me");
  if (!response.ok) throw new Error(await parseError(response));
  return (await response.json()) as AuthUser;
}

export async function createRepairJob(
  submission: RepairSubmission,
  zipFile?: File | null,
): Promise<RepairJobCreated> {
  let response: Response;
  if (zipFile) {
    const form = new FormData();
    form.append("project_zip", zipFile);
    form.append("failing_tests", JSON.stringify(submission.failing_tests));
    form.append("population_size", String(submission.population_size));
    form.append("max_generations", String(submission.max_generations));
    form.append("llm_strategy", submission.llm_strategy);
    form.append("max_cost_usd", String(submission.max_cost_usd));
    if (submission.project_name) form.append("project_name", submission.project_name);
    if (submission.bug_description) form.append("bug_description", submission.bug_description);
    if (submission.language) form.append("language", submission.language);
    response = await apiFetch("/api/v1/repair", { method: "POST", body: form });
  } else {
    response = await apiFetch("/api/v1/repair", {
      method: "POST",
      body: JSON.stringify(submission),
    });
  }
  if (!response.ok) throw new Error(await parseError(response));
  return (await response.json()) as RepairJobCreated;
}

export async function getRepairJob(jobId: string): Promise<{
  job: {
    status: string;
    result_diff: string | null;
    result_summary: string | null;
    best_fitness: number | null;
    cost_usd: number;
    total_tokens: number;
    current_generation: number;
    max_generations: number;
    error_message: string | null;
  };
  patches: Array<{
    generation: number;
    fitness: number;
    diff: string;
    tier: string;
    summary: string | null;
    operators_used: { primary?: string };
    cost_usd: number;
  }>;
}> {
  const response = await apiFetch(`/api/v1/repair/${jobId}`);
  if (!response.ok) throw new Error(await parseError(response));
  return response.json();
}


export type RepairJobSummary = {
  job_id: string;
  status?: string;
  project_id?: string;
  title?: string;
  created_at?: string;
};

/** List repair jobs (simple summary). */
export async function listRepairJobs(): Promise<RepairJobSummary[]> {
  const response = await apiFetch(`/api/v1/repair`);
  if (!response.ok) throw new Error(await parseError(response));
  return (await response.json()) as RepairJobSummary[];
}
/** Consume SSE with Authorization header (EventSource cannot set Bearer). */
export async function streamRepairProgress(
  jobId: string,
  onEvent: (event: SseEvent) => void,
  signal?: AbortSignal,
): Promise<void> {
  const response = await apiFetch(`/api/v1/repair/${jobId}/progress`, { signal });
  if (!response.ok) throw new Error(await parseError(response));
  if (!response.body) throw new Error("No SSE body");

  const reader = response.body.getReader();
  const decoder = new TextDecoder();
  let buffer = "";

  while (true) {
    const { done, value } = await reader.read();
    if (done) break;
    buffer += decoder.decode(value, { stream: true });
    const chunks = buffer.split("\n\n");
    buffer = chunks.pop() ?? "";
    for (const chunk of chunks) {
      const dataLine = chunk
        .split("\n")
        .map((l) => l.trimEnd())
        .find((l) => l.startsWith("data:"));
      if (!dataLine) continue;
      const raw = dataLine.slice(5).trim();
      if (!raw || raw === "[DONE]") continue;
      try {
        onEvent(JSON.parse(raw) as SseEvent);
      } catch {
        /* ignore malformed */
      }
    }
  }
}
