import type { OrgRole } from "./org-permissions";

export const canManageCategories = (caller: OrgRole) => caller === "ADMIN";
