import { deviceKind } from "@/lib/auth/session-view";
import {
  CircleHelpIcon,
  MonitorIcon,
  SmartphoneIcon,
  TabletIcon,
} from "../shared/icons";

const ICONS = {
  phone: SmartphoneIcon,
  tablet: TabletIcon,
  desktop: MonitorIcon,
  unknown: CircleHelpIcon,
};

export default function DeviceIcon({
  userAgent,
}: {
  userAgent: string | null;
}) {
  const Glyph = ICONS[deviceKind(userAgent)];
  return (
    <span className="grid size-10 shrink-0 place-items-center rounded-control bg-hover text-secondary">
      <Glyph />
    </span>
  );
}
