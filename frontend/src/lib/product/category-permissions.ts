import type { OrgRole } from "../org/org-permissions";

export const canManageCategories = (caller: OrgRole) => caller === "ADMIN";
