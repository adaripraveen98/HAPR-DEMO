import tailwindcss from "@tailwindcss/vite";
import react from "@vitejs/plugin-react";
import { tanstackStart } from "@tanstack/react-start/plugin/vite";
import { defineConfig } from "vite";
import tsconfigPaths from "vite-tsconfig-paths";

export default defineConfig({
  plugins: [tanstackStart({ server: { entry: "server" } }), react(), tsconfigPaths(), tailwindcss()],
  server: {
    port: 5173,
    strictPort: false,
  },
});
