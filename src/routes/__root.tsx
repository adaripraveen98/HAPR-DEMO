import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import {
  Outlet,
  Link,
  createRootRouteWithContext,
  HeadContent,
  Scripts,
  useRouter,
  useRouterState,
} from "@tanstack/react-router";
import { useEffect, useState, type ReactNode } from "react";
import { getStoredUser } from "../lib/api";

import appCss from "../styles.css?url";

function NotFoundComponent() {
  return (
    <div className="flex min-h-screen items-center justify-center bg-background px-4">
      <div className="max-w-md text-center">
        <h1 className="text-7xl font-bold text-foreground">404</h1>
        <h2 className="mt-4 text-xl font-semibold text-foreground">Page not found</h2>
        <p className="mt-2 text-sm text-muted-foreground">
          The page you're looking for doesn't exist or has been moved.
        </p>
        <div className="mt-6">
          <Link
            to="/"
            className="inline-flex items-center justify-center rounded-md bg-primary px-4 py-2 text-sm font-medium text-primary-foreground transition-colors hover:bg-primary/90"
          >
            Go home
          </Link>
        </div>
      </div>
    </div>
  );
}

function ErrorComponent({ error, reset }: { error: Error; reset: () => void }) {
  console.error(error);
  const router = useRouter();

  return (
    <div className="flex min-h-screen items-center justify-center bg-background px-4">
      <div className="max-w-md text-center">
        <h1 className="text-xl font-semibold tracking-tight text-foreground">
          This page didn't load
        </h1>
        <p className="mt-2 text-sm text-muted-foreground">
          Something went wrong on our end. You can try refreshing or head back home.
        </p>
        <div className="mt-6 flex flex-wrap justify-center gap-2">
          <button
            onClick={() => {
              router.invalidate();
              reset();
            }}
            className="inline-flex items-center justify-center rounded-md bg-primary px-4 py-2 text-sm font-medium text-primary-foreground transition-colors hover:bg-primary/90"
          >
            Try again
          </button>
          <a
            href="/"
            className="inline-flex items-center justify-center rounded-md border border-input bg-background px-4 py-2 text-sm font-medium text-foreground transition-colors hover:bg-accent"
          >
            Go home
          </a>
        </div>
      </div>
    </div>
  );
}

export const Route = createRootRouteWithContext<{ queryClient: QueryClient }>()({
  head: () => ({
    meta: [
      { charSet: "utf-8" },
      { name: "viewport", content: "width=device-width, initial-scale=1" },
      { title: "HAPR — Hybrid LLM + Genetic APR Engine" },
      {
        name: "description",
        content:
          "Local-first hybrid APR: Spoon GA, Ollama, FastAPI jobs, and Defects4J CLI.",
      },
      { property: "og:title", content: "HAPR — Hybrid LLM + Genetic APR Engine" },
      {
        property: "og:description",
        content:
          "Adaptive genetic search with local LLM mutations, real Maven fitness, and a live repair dashboard.",
      },
      { property: "og:type", content: "website" },
      { name: "twitter:card", content: "summary_large_image" },
    ],
    links: [
      {
        rel: "stylesheet",
        href: appCss,
      },
      { rel: "icon", href: "/favicon.ico", type: "image/x-icon" },
      { rel: "preconnect", href: "https://fonts.googleapis.com" },
      {
        rel: "preconnect",
        href: "https://fonts.gstatic.com",
        crossOrigin: "anonymous",
      },
      {
        rel: "stylesheet",
        href: "https://fonts.googleapis.com/css2?family=Instrument+Serif:ital@0;1&family=Inter:wght@400;500;600;700&family=JetBrains+Mono:wght@400;500;600&display=swap",
      },
    ],
  }),
  shellComponent: RootShell,
  component: RootComponent,
  notFoundComponent: NotFoundComponent,
  errorComponent: ErrorComponent,
});

function RootShell({ children }: { children: ReactNode }) {
  return (
    <html lang="en">
      <head>
        <HeadContent />
      </head>
      <body>
        {children}
        <Scripts />
      </body>
    </html>
  );
}

function RootComponent() {
  const { queryClient } = Route.useRouteContext();
  const pathname = useRouterState({ select: (state) => state.location.pathname });
  const usesDashboardShell = ["/", "/landing", "/login", "/console", "/auth", "/jobs", "/explorer", "/bug"].includes(pathname);

  return (
    <QueryClientProvider client={queryClient}>
      {usesDashboardShell ? <Outlet /> : (
        <div className={`flex min-h-screen flex-col ${pathname === "/demo" ? "dashboard-ui bg-black text-white" : ""}`}>
          <SiteHeader />
          <main className="flex-1"><Outlet /></main>
          <SiteFooter />
        </div>
      )}
    </QueryClientProvider>
  );
}

function SiteHeader() {
  const [email, setEmail] = useState<string | null>(null);

  useEffect(() => {
    setEmail(getStoredUser()?.email ?? null);
  }, []);

  return (
    <header className="sticky top-0 z-40 border-b border-border bg-background/85 backdrop-blur">
      <div className="mx-auto flex h-14 max-w-6xl items-center justify-between px-6">
        <Link to="/" className="flex items-baseline gap-2">
          <span className="font-mono text-sm font-semibold tracking-tight text-foreground">
            HAPR
          </span>
          <span className="label hidden sm:inline">Hybrid APR Engine</span>
        </Link>
        <nav className="flex items-center gap-1 text-sm">
          <HeaderLink to="/">Overview</HeaderLink>
          <HeaderLink to="/docs">Docs</HeaderLink>
          <HeaderLink to="/demo">Demo</HeaderLink>
          <HeaderLink to="/fix">Fix Code</HeaderLink>
          {email ? (
            <span className="ml-2 hidden font-mono text-[11px] text-muted-foreground sm:inline">
              {email}
            </span>
          ) : (
            <HeaderLink to="/login">Login</HeaderLink>
          )}
          <a
            href="https://github.com"
            className="ml-2 rounded-sm border border-border bg-background px-3 py-1.5 font-mono text-xs text-foreground transition-colors hover:border-accent hover:text-accent"
          >
            ↗ GitHub
          </a>
        </nav>
      </div>
    </header>
  );
}

function HeaderLink({
  to,
  children,
}: {
  to: "/" | "/docs" | "/demo" | "/fix" | "/login" | "/register";
  children: ReactNode;
}) {
  return (
    <Link
      to={to}
      activeOptions={{ exact: to === "/" }}
      className="rounded-sm px-3 py-1.5 text-muted-foreground transition-colors hover:text-foreground"
      activeProps={{ className: "text-foreground font-medium" }}
    >
      {children}
    </Link>
  );
}

function SiteFooter() {
  return (
    <footer className="border-t border-border">
      <div className="mx-auto grid max-w-6xl gap-6 px-6 py-10 text-sm sm:grid-cols-3">
        <div>
          <div className="font-mono text-sm font-semibold text-foreground">HAPR</div>
          <p className="mt-2 text-muted-foreground">
            Hybrid LLM + Genetic Algorithm Automated Program Repair.
          </p>
        </div>
        <div>
          <div className="label">Project</div>
          <ul className="mt-2 space-y-1 text-muted-foreground">
            <li><Link to="/docs" className="hover:text-foreground">Documentation</Link></li>
            <li><Link to="/demo" className="hover:text-foreground">Repair demo</Link></li>
          </ul>
        </div>
        <div>
          <div className="label">Reference</div>
          <p className="mt-2 text-muted-foreground">
            Baseline: Krafczyk &amp; Schmid, SANER 2026. Benchmark: Defects4J 2.0.
          </p>
        </div>
      </div>
      <div className="border-t border-border px-6 py-4 font-mono text-xs text-muted-foreground">
        <div className="mx-auto flex max-w-6xl items-center justify-between">
          <span>© 2026 HAPR Research · MIT (planned)</span>
          <span>v0.1 — draft</span>
        </div>
      </div>
    </footer>
  );
}
