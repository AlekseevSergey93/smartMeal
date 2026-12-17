/** Reads the `roles` claim of the access token (ADR-8). The signature is checked by the server, not here. */
export function rolesOf(token: string): string[] {
  try {
    const payload = token.split('.')[1];
    const json = atob(payload.replace(/-/g, '+').replace(/_/g, '/'));
    const roles = JSON.parse(json).roles;
    return Array.isArray(roles) ? roles.map(String) : [];
  } catch {
    return [];
  }
}
