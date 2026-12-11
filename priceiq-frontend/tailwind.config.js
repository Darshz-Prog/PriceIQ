/** @type {import('tailwindcss').Config} */
export default {
  content: ["./index.html", "./src/**/*.{js,jsx}"],
  theme: {
    extend: {
      fontFamily: {
        sans: ['"Public Sans"', "system-ui", "sans-serif"],
        display: ['"Fraunces"', 'Georgia', "serif"],
        mono: ['"IBM Plex Mono"', "ui-monospace", "monospace"],
      },
      colors: {
        page: "#f2ecdd",
        paper: "#fbf7ee",
        ink: "#16213b",
        "ink-soft": "#525c6e",
        tag: "#f4c84a",
        drop: "#0f6b56",
        rise: "#b23a2b",
      },
    },
  },
  plugins: [],
};
