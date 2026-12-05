import AssignConversationForm from "./assign-conversation-form";

type Props = React.ComponentProps<typeof AssignConversationForm>;

export default function CompactAssignment(props: Omit<Props, "idPrefix">) {
  return (
    <div className="basis-full sm:basis-56 xl:hidden">
      <AssignConversationForm {...props} idPrefix="assignee-compact" />
    </div>
  );
}
