export const CURRENT_ORG_COOKIE = "connecta_org";

const ORG_ROUTE =
  /^\/organizations\/([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})(?:\/|$)/i;

export function orgIdFromPath(pathname: string): string | undefined {
  return ORG_ROUTE.exec(pathname)?.[1];
}

export function selectCurrentOrganization<T extends { id: string }>(
  organizations: T[],
  pathname: string,
  remembered?: string,
): T | undefined {
  const fromPath = orgIdFromPath(pathname);
  return (
    organizations.find((org) => org.id === fromPath) ??
    organizations.find((org) => org.id === remembered) ??
    organizations[0]
  );
}
