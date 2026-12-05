import "server-only";

import { getSetupStatus } from "../shared/api";

export async function isSetupRequired(): Promise<boolean> {
  try {
    return (await getSetupStatus()).setupRequired;
  } catch {
    return false;
  }
}
