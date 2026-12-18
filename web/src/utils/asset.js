// Resolves a public asset path relative to Vite's configured base so the site works
// from https://hdlopesrocha.github.io/readme/ as well as from any local folder.
export function asset(path) {
  const clean = String(path).replace(/^\/+/, '');
  return `${import.meta.env.BASE_URL}${clean}`;
}
