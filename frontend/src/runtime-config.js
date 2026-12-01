// Production is one website. Local Vite servers proxy /api to the same backend.
export const API_BASE = (import.meta.env.VITE_API_BASE_URL || '').replace(/\/$/, '');
export function portalOrigin(portal) {
  if (import.meta.env.PROD) return window.location.origin;
  const configured = portal === 'manager' ? import.meta.env.VITE_MANAGER_ORIGIN : import.meta.env.VITE_USER_ORIGIN;
  return (configured || `http://localhost:${portal === 'manager' ? 5175 : 5173}`).replace(/\/+$/, '');
}
