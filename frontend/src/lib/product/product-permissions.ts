import type { OrgRole } from "../org/org-permissions";

export const canManageProducts = (caller: OrgRole) => caller === "ADMIN";
