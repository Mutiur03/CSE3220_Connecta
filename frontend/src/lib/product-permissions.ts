import type { OrgRole } from "./org-permissions";

export const canManageProducts = (caller: OrgRole) => caller === "ADMIN";
