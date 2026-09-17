import { createFileRoute, useNavigate } from "@tanstack/react-router";
import Hero3Landing from "../components/hero3/Hero3Landing";

export const Route = createFileRoute("/landing")({ component: LandingPage });

function LandingPage() {
  const navigate = useNavigate();

  return (
    <Hero3Landing
      onGetStarted={() => void navigate({ to: "/login" })}
      onOpenRoute={(route) => void navigate({ to: route })}
    />
  );
}

export default LandingPage;
