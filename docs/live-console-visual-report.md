# Live Repair Console Visual Report

Date: 2026-09-08
Route: `/console`
Frontend: Vite dev server at `http://localhost:5173`

## Test Run

- Started the frontend with `npm run dev`.
- Opened `/console` in a browser.
- Verified the unauthenticated login screen renders.
- Verified the authenticated console shell by seeding the same local session shape used by the app.
- Captured desktop and mobile viewport screenshots.
- Attempted to start the documented backend with `docker compose up -d`.

## Result

The supplied `hapr-console` design is rendering in the main application. The initial console state includes:

- HAPR execution-console header and phase navigation
- Live module graph canvas
- Standby/status panel
- Suspicion index with heat legend
- Event log with initial timeline entries
- Run and reset controls

The console is visually coherent at desktop size, and the mobile layout responds by stacking the graph and status panels.

## Screenshots

### Desktop

Authenticated initial state at approximately 1000x844. The graph, status panel, suspicion index, and event log are visible. The phase navigation uses horizontal scrolling when its labels exceed the available header width.

Screenshot: [live-console-desktop.png](live-console-desktop.png)

### Mobile

Authenticated initial state at 390x844. The header controls wrap, the graph scales to the viewport, and the status panel moves below the graph.

Screenshot: [live-console-mobile.png](live-console-mobile.png)

## Dummy Project Run

The repair target is [dummy-buggy-project](../backend/storage/dummy-buggy-project). It is a Python project with three intentional defects in `calculator.py` and four pytest cases. The initial local test run produced **3 failed, 1 passed**, confirming the fixture is genuinely broken.

The console Start action now submits:

- project: `hapr-dummy-buggy-project`
- container path: `/app/storage/dummy-buggy-project`
- language: Python
- failing tests: all four `tests/test_calculator.py` cases
- strategy: classical, five generations

## Full-State Screenshots

The full preview route is `/console?preview=full`. It represents the event states that a successful backend stream drives: mapping, heatmap, drilldown, and patch reveal.

- [Full desktop console](live-console-full-desktop.png)
- [Patch diff modal](live-console-patch-modal.png)
- [Full mobile console](live-console-full-mobile.png)

The patch action was initially blocked by the event log overlapping the status rail. The console layout was adjusted so the main surface and right rail can scroll instead of intercepting the patch control.

## Docker-Backed Verification

Docker Desktop was subsequently started and the full stack was brought online. The API health endpoint returned HTTP 200, and the real browser login succeeded.

The dummy repair then streamed these live events:

- `job.queued`
- `job.started`
- five `generation.completed` events
- `job.completed`

The engine executed the dummy Python project inside the container and reported the expected failing suite before producing heuristic candidates. The frontend event mapper was updated to recognize the backend's `generation.completed` and `job.completed` names, allowing the graph to reach **Patch Reveal**.

Live Docker-backed captures:

- [Docker-backed full console](live-console-docker-run.png)
- [Docker-backed patch modal](live-console-docker-patch-modal.png)
- [Docker-backed mobile console](live-console-docker-mobile.png)

## Findings

### 1. Backend unavailable in this environment

`docker compose up -d` could not start because Docker Desktop's Linux engine was unavailable. The browser login request to `http://127.0.0.1:8081/api/v1/auth/me` therefore failed with `ERR_CONNECTION_REFUSED`.

The real login flow, repair-job submission, and SSE event stream remain unverified in this run. The screenshots validate the frontend shell and initial event-log state only.

### 2. Desktop Patch action is below the first viewport

The right status rail continues below the viewport after the suspicion legend, so the `Patch pending...` action is not visible in the desktop capture without scrolling. Because the console root uses a viewport-height container with hidden overflow, this may make the action difficult to reach during a real run.

### 3. Mobile lower content is clipped

At 390x844, the event log begins while the status rail is still extending below the viewport. The bottom of the suspicion list is partially obscured/clipped. The mobile layout should either allow page scrolling or use an explicitly scrollable content region with a stable event-log height.

### 4. React Flow attribution warning

The browser console reports a React Flow warning because the design sets `proOptions.hideAttribution: true`. If this is not covered by an appropriate React Flow license, attribution should remain visible.

### 5. Existing TanStack route export warnings

The dev console reports existing route code-splitting warnings for exported page components in several route files. These warnings are unrelated to the console visual integration.

## Recommended Follow-up

1. Start Docker Desktop and repeat the login, Run, SSE streaming, patch, and Reset flows.
2. Adjust the console's mobile overflow behavior so the status rail and event log do not overlap or clip.
3. Decide whether the Patch action should remain in the right rail or move into a sticky/visible action area.
4. Confirm the React Flow attribution requirement before shipping.
