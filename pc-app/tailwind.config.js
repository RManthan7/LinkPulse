/** @type {import('tailwindcss').Config} */
export default {
  darkMode: 'class',
  content: ['./index.html', './src/**/*.{ts,tsx}'],
  theme: {
    extend: {
      colors: {
        'status-connected': '#2DD4BF',
        'status-warning': '#FFB873',
        'dark-primary': '#4CD7F6',
        'dark-accent': '#06B6D4',
        'dark-on-primary': '#003640',
        'dark-surface': '#0E1416',
        'dark-surface-container-lowest': '#090F11',
        'dark-surface-container-low': '#171D1E',
        'dark-surface-container': '#1B2122',
        'dark-surface-container-high': '#252B2D',
        'dark-surface-container-highest': '#303638',
        'dark-on-surface': '#DEE3E6',
        'dark-on-surface-variant': '#BCC9CD',
        'dark-outline-variant': '#3D494C',
      },
      fontFamily: {
        headline: ['"Wix Madefor Display"', 'system-ui', 'sans-serif'],
        body: ['"Instrument Sans"', 'system-ui', 'sans-serif'],
        mono: ['"Red Hat Mono"', 'ui-monospace', 'monospace'],
      },
    },
  },
  plugins: [],
};
