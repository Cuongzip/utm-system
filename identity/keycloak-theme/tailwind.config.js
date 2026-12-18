/** @type {import('tailwindcss').Config} */
export default {
  content: [
    "./index.html",
    "./src/**/*.{js,ts,jsx,tsx}",
  ],
  theme: {
    extend: {
      fontFamily: {
        sans: ["var(--font-sans)"],
        mono: ["var(--font-mono)"],
      },
      colors: {
        utm: {
          primary: "#334155",
          primaryHover: "#1E293B",
          primaryActive: "#0F172A",
        },
      },
    },
  },
  plugins: [],
};
