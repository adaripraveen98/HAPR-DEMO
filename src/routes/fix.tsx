import { createFileRoute } from "@tanstack/react-router";
import { useMutation } from "@tanstack/react-query";
import { useState, type ChangeEvent } from "react";
import { apiUrl } from "../lib/api";

export const Route = createFileRoute("/fix")({
  head: () => ({
    meta: [
      { title: "Fix Code — HAPR" },
      {
        name: "description",
        content:
          "Paste buggy code and an error message. HAPR-Assist proposes a locally generated corrected version with root-cause analysis.",
      },
      { property: "og:title", content: "Fix Code — HAPR" },
      {
        property: "og:description",
        content: "Local single-file code repair. No external model calls.",
      },
    ],
  }),
  component: FixPage,
});

const LANGUAGES = [
  "python",
  "javascript",
  "typescript",
  "java",
  "c",
  "cpp",
  "csharp",
  "go",
  "rust",
  "ruby",
  "php",
  "kotlin",
  "swift",
  "sql",
  "bash",
  "other",
];

const SAMPLES: Record<string, { language: string; code: string; errorMessage: string; intent: string }> = {
  python: {
    language: "python",
    code: `def average(nums):\n    total = 0\n    for n in nums:\n        total += n\n    return total / len(nums)\n\nprint(average([]))\n`,
    errorMessage: `Traceback (most recent call last):\n  File "avg.py", line 7, in <module>\n    print(average([]))\n  File "avg.py", line 5, in average\n    return total / len(nums)\nZeroDivisionError: division by zero`,
    intent: "Return 0 for an empty list instead of throwing ZeroDivisionError.",
  },
  javascript: {
    language: "javascript",
    code: `function calculateTotal(items) {\n  let total = 0;\n  for (let i = 0; i <= items.length; i++) {\n    total += items[i].price;\n  }\n  return total;\n}\n`,
    errorMessage: `TypeError: Cannot read properties of undefined (reading 'price')\n    at calculateTotal (app.js:4:23)`,
    intent: "Safely sum prices without out-of-bounds array iteration.",
  },
  typescript: {
    language: "typescript",
    code: `interface User {\n  id: string;\n  profile?: { email: string };\n}\n\nfunction getEmail(user: User): string {\n  return user.profile.email.toLowerCase();\n}\n`,
    errorMessage: `TypeError: Cannot read properties of undefined (reading 'email')`,
    intent: "Safely return user email or fallback using optional chaining.",
  },
  csharp: {
    language: "csharp",
    code: `public class Processor {\n    public int GetFirstLength(string[] items) {\n        return items[0].Length;\n    }\n}\n`,
    errorMessage: `System.NullReferenceException: Object reference not set to an instance of an object.\n   at Processor.GetFirstLength(String[] items)`,
    intent: "Handle null or empty string array without throwing NullReferenceException.",
  },
  go: {
    language: "go",
    code: `package main\n\nimport "fmt"\n\nfunc GetFirst(arr []int) int {\n\treturn arr[0]\n}\n\nfunc main() {\n\tvar items []int\n\tfmt.Println(GetFirst(items))\n}\n`,
    errorMessage: `panic: runtime error: index out of range [0] with length 0`,
    intent: "Return 0 if slice is empty or nil.",
  },
  rust: {
    language: "rust",
    code: `fn parse_port(val: Option<&str>) -> u16 {\n    val.unwrap().parse::<u16>().unwrap()\n}\n`,
    errorMessage: `thread 'main' panicked at 'called \`Option::unwrap()\` on a \`None\` value'`,
    intent: "Safely parse port with default fallback 8080 if Option is None.",
  },
  cpp: {
    language: "cpp",
    code: `#include <iostream>\n\nint get_first_val(int* ptr) {\n    return *ptr;\n}\n\nint main() {\n    int* data = nullptr;\n    std::cout << get_first_val(data) << std::endl;\n    return 0;\n}\n`,
    errorMessage: `Segmentation fault (core dumped)`,
    intent: "Guard against dereferencing nullptr.",
  },
  java: {
    language: "java",
    code: `public class MathUtils {\n    public static double average(int[] nums) {\n        int sum = 0;\n        for (int n : nums) {\n            sum += n;\n        }\n        return sum / nums.length;\n    }\n}\n`,
    errorMessage: `java.lang.ArithmeticException: / by zero\n\tat MathUtils.average(MathUtils.java:7)`,
    intent: "Return 0.0 when input array is empty.",
  }
};

function FixPage() {
  const [language, setLanguage] = useState("python");
  const [code, setCode] = useState("");
  const [errorMessage, setErrorMessage] = useState("");
  const [intent, setIntent] = useState("");
  const [copied, setCopied] = useState(false);

  const mutation = useMutation({
    mutationFn: async () => {
      const response = await fetch(apiUrl("/api/v1/fix"), {
        method: "POST",
        headers: { "content-type": "application/json" },
        body: JSON.stringify({ code, language, errorMessage, intent }),
      });
      if (!response.ok) {
        const text = await response.text().catch(() => "");
        throw new Error(text || `Repair request failed (${response.status})`);
      }
      return (await response.json()) as {
        summary: string;
        rootCause: string;
        fixedCode: string;
        changes: string[];
        confidence: "low" | "medium" | "high";
        warnings: string[];
      };
    },
  });

  const loadSample = (langKey: string = "python") => {
    const s = SAMPLES[langKey] || SAMPLES.python;
    setLanguage(s.language);
    setCode(s.code);
    setErrorMessage(s.errorMessage);
    setIntent(s.intent);
  };

  const onFileUpload = async (e: ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file) return;
    if (file.size > 200_000) {
      alert("File too large (>200KB). Paste a smaller snippet.");
      return;
    }
    const text = await file.text();
    setCode(text);
    const ext = file.name.split(".").pop()?.toLowerCase();
    const map: Record<string, string> = {
      py: "python", js: "javascript", jsx: "javascript",
      ts: "typescript", tsx: "typescript", java: "java",
      c: "c", h: "c", cpp: "cpp", cc: "cpp", hpp: "cpp",
      cs: "csharp", go: "go", rs: "rust", rb: "ruby",
      php: "php", kt: "kotlin", swift: "swift", sql: "sql",
      sh: "bash",
    };
    if (ext && map[ext]) setLanguage(map[ext]);
  };

  const copyFix = async () => {
    if (!mutation.data) return;
    await navigator.clipboard.writeText(mutation.data.fixedCode);
    setCopied(true);
    setTimeout(() => setCopied(false), 1500);
  };

  return (
    <div className="mx-auto max-w-6xl px-6 py-10">
      <div className="mb-8 border-b border-border pb-6">
        <div className="label">Live tool</div>
        <h1 className="mt-2 font-serif text-4xl italic text-foreground">
          Fix Code
        </h1>
        <p className="mt-3 max-w-2xl text-sm text-muted-foreground">
          Paste a single source file plus (optionally) an error message or the
          intended behavior. HAPR-Assist supports <b>Java, JavaScript, Python, TypeScript, C#, Go, Rust, C/C++</b>.
        </p>
        <div className="mt-4 flex flex-wrap items-center gap-2">
          <span className="text-xs text-muted-foreground font-mono">Load 1-Click Sample:</span>
          {Object.keys(SAMPLES).map((key) => (
            <button
              key={key}
              type="button"
              onClick={() => loadSample(key)}
              className="rounded border border-border bg-card px-2.5 py-1 font-mono text-xs uppercase tracking-wide text-foreground hover:bg-accent hover:text-white transition-colors"
            >
              {key}
            </button>
          ))}
        </div>
      </div>

      <div className="grid gap-6 lg:grid-cols-2">
        {/* INPUT COLUMN */}
        <section className="space-y-4">
          <div className="flex items-center justify-between gap-2">
            <div className="flex items-center gap-2">
              <label htmlFor="lang" className="label">Language</label>
              <select
                id="lang"
                value={language}
                onChange={(e) => setLanguage(e.target.value)}
                className="rounded-sm border border-border bg-background px-2 py-1 font-mono text-xs text-foreground"
              >
                {LANGUAGES.map((l) => (
                  <option key={l} value={l}>{l}</option>
                ))}
              </select>
            </div>
            <div className="flex items-center gap-2">
              <label className="cursor-pointer rounded-sm border border-border px-2 py-1 font-mono text-xs text-muted-foreground hover:text-foreground">
                Upload file
                <input
                  type="file"
                  className="hidden"
                  onChange={onFileUpload}
                  accept=".py,.js,.jsx,.ts,.tsx,.java,.c,.h,.cpp,.cc,.hpp,.cs,.go,.rs,.rb,.php,.kt,.swift,.sql,.sh,.txt"
                />
              </label>
              <button
                type="button"
                onClick={() => loadSample(language)}
                className="rounded-sm border border-border px-2 py-1 font-mono text-xs text-muted-foreground hover:text-foreground"
              >
                Load sample
              </button>
            </div>
          </div>

          <div>
            <label htmlFor="code" className="label">Source code</label>
            <textarea
              id="code"
              value={code}
              onChange={(e) => setCode(e.target.value)}
              placeholder="Paste a single file of buggy code here…"
              spellCheck={false}
              className="mt-1 h-80 w-full resize-y rounded-sm border border-border bg-card p-3 font-mono text-xs leading-relaxed text-foreground focus:outline-none focus:ring-1 focus:ring-accent"
            />
            <div className="mt-1 font-mono text-[10px] text-muted-foreground">
              {code.length.toLocaleString()} / 40,000 chars
            </div>
          </div>

          <div>
            <label htmlFor="err" className="label">Error message or failing output (optional)</label>
            <textarea
              id="err"
              value={errorMessage}
              onChange={(e) => setErrorMessage(e.target.value)}
              placeholder="Paste the stack trace, compiler error, or observed wrong output…"
              spellCheck={false}
              className="mt-1 h-28 w-full resize-y rounded-sm border border-border bg-card p-3 font-mono text-xs leading-relaxed text-foreground focus:outline-none focus:ring-1 focus:ring-accent"
            />
          </div>

          <div>
            <label htmlFor="intent" className="label">Intended behavior (optional)</label>
            <textarea
              id="intent"
              value={intent}
              onChange={(e) => setIntent(e.target.value)}
              placeholder="One line: what should this code do when it works?"
              className="mt-1 h-16 w-full resize-y rounded-sm border border-border bg-card p-3 text-sm text-foreground focus:outline-none focus:ring-1 focus:ring-accent"
            />
          </div>

          <div className="flex items-center gap-3">
            <button
              type="button"
              disabled={mutation.isPending || code.trim().length === 0}
              onClick={() => mutation.mutate()}
              className="rounded-sm bg-primary px-4 py-2 font-mono text-xs font-semibold uppercase tracking-wide text-primary-foreground transition-opacity hover:opacity-90 disabled:cursor-not-allowed disabled:opacity-40"
            >
              {mutation.isPending ? "Analyzing…" : "Repair code"}
            </button>
            {mutation.isPending && (
              <span className="font-mono text-xs text-muted-foreground">
                Consulting local repair API…
              </span>
            )}
          </div>
        </section>

        {/* OUTPUT COLUMN */}
        <section className="space-y-4">
          <div className="label">Repair result</div>

          {mutation.isIdle && (
            <div className="rounded-sm border border-dashed border-border bg-card/50 p-6 text-sm text-muted-foreground">
              Output will appear here. The model returns a corrected file plus
              a root-cause explanation and a list of changes.
            </div>
          )}

          {mutation.isError && (
            <div className="rounded-sm border border-destructive/40 bg-destructive/5 p-4">
              <div className="font-mono text-xs font-semibold text-destructive">Repair failed</div>
              <p className="mt-1 text-sm text-foreground">
                {mutation.error instanceof Error
                  ? mutation.error.message
                  : "Unknown error"}
              </p>
            </div>
          )}

          {mutation.data && (
            <div className="space-y-4">
              <div className="rounded-sm border border-border bg-card p-4">
                <div className="flex items-center justify-between">
                  <div className="label">Summary</div>
                  <span className={confidenceBadgeClass(mutation.data.confidence)}>
                    confidence: {mutation.data.confidence}
                  </span>
                </div>
                <p className="mt-2 text-sm text-foreground">{mutation.data.summary}</p>
              </div>

              <div className="rounded-sm border border-border bg-card p-4">
                <div className="label">Root cause</div>
                <p className="mt-2 text-sm text-foreground">{mutation.data.rootCause}</p>
              </div>

              {mutation.data.changes.length > 0 && (
                <div className="rounded-sm border border-border bg-card p-4">
                  <div className="label">Changes</div>
                  <ul className="mt-2 list-disc space-y-1 pl-5 text-sm text-foreground">
                    {mutation.data.changes.map((c, i) => (
                      <li key={i}>{c}</li>
                    ))}
                  </ul>
                </div>
              )}

              <div className="rounded-sm border border-border bg-card">
                <div className="flex items-center justify-between border-b border-border px-4 py-2">
                  <div className="label">Fixed code</div>
                  <button
                    type="button"
                    onClick={copyFix}
                    className="rounded-sm border border-border px-2 py-1 font-mono text-[10px] uppercase tracking-wide text-muted-foreground hover:text-foreground"
                  >
                    {copied ? "Copied ✓" : "Copy"}
                  </button>
                </div>
                <pre className="max-h-[32rem] overflow-auto p-4 font-mono text-xs leading-relaxed text-foreground">
{mutation.data.fixedCode}
                </pre>
              </div>

              {mutation.data.warnings.length > 0 && (
                <div className="rounded-sm border border-accent/40 bg-accent/5 p-4">
                  <div className="label">Warnings & assumptions</div>
                  <ul className="mt-2 list-disc space-y-1 pl-5 text-sm text-foreground">
                    {mutation.data.warnings.map((w, i) => (
                      <li key={i}>{w}</li>
                    ))}
                  </ul>
                </div>
              )}
            </div>
          )}

          <div className="rounded-sm border border-border bg-muted/30 p-4 text-xs text-muted-foreground">
            <div className="label mb-1">Scope & limits</div>
            <ul className="list-disc space-y-1 pl-4">
              <li>Single-file repair. Whole-project fixing is not supported.</li>
              <li>No compilation or test execution — patches are not validated.</li>
              <li>Max 40,000 characters per submission.</li>
              <li>Always review the diff before applying it to your project.</li>
            </ul>
          </div>
        </section>
      </div>
    </div>
  );
}

function confidenceBadgeClass(c: "low" | "medium" | "high") {
  const base =
    "rounded-sm border px-2 py-0.5 font-mono text-[10px] uppercase tracking-wide";
  if (c === "high") return `${base} border-emerald-500/40 bg-emerald-500/10 text-emerald-600`;
  if (c === "medium") return `${base} border-accent/40 bg-accent/10 text-accent`;
  return `${base} border-muted-foreground/30 bg-muted text-muted-foreground`;
}