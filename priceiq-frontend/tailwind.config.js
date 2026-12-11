/** @type {import('tailwindcss').Config} */
export default {
  content: ["./index.html", "./src/**/*.{js,jsx}"],
  theme: {
    extend: {
      fontFamily: {
        sans: ['"Public Sans"', "system-ui", "sans-serif"],
        display: ['"Familjen Grotesk"', '"Public Sans"', "sans-serif"],
      },
      colors: {
        page: "#EDEFEC",
        ink: "#1D2B44",
        tag: "#F2CF3A",
        drop: "#12775F",
        rise: "#BE3B2D",
      },
    },
  },
  plugins: [],
};
