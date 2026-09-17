import { createFileRoute, useNavigate } from "@tanstack/react-router";
import { LoginPage } from "../components/hero3/LoginPage";

export const Route = createFileRoute("/login")({
  head: () => ({
    meta: [
      { title: "Login — HAPR" },
      { name: "description", content: "Sign in to submit repair jobs." },
    ],
  }),
  component: LoginRoute,
});

function LoginRoute() {
  const navigate = useNavigate();

  return <LoginPage onBackToHome={() => void navigate({ to: "/landing" })} />;
}
