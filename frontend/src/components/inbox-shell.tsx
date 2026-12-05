import type { ReactNode } from "react";

type Props = {
  list: ReactNode;
  children: ReactNode;
  threadOpen: boolean;
  details?: ReactNode;
};

export default function InboxShell({
  list,
  children,
  threadOpen,
  details,
}: Props) {
  return (
    <div data-inbox className="flex min-h-0 flex-1">
      <div
        className={`min-h-0 w-full flex-col border-line bg-surface lg:flex lg:w-[340px] lg:shrink-0 lg:border-r ${
          threadOpen ? "hidden" : "flex"
        }`}
      >
        {list}
      </div>
      <div
        className={`min-h-0 min-w-0 flex-1 flex-col bg-surface lg:flex ${
          threadOpen ? "flex" : "hidden"
        }`}
      >
        {children}
      </div>
      {details}
    </div>
  );
}
