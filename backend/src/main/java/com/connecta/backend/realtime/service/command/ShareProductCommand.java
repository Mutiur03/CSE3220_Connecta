package com.connecta.backend.realtime.service.command;

import com.connecta.backend.realtime.service.session.RealtimeGrant;
import com.connecta.backend.share.service.ProductShareService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class ShareProductCommand implements RealtimeCommand {
    static final String NAME = "products.share";

    private final ProductShareService shares;

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public Object run(RealtimeGrant grant, CommandArgs args) {
        return shares.share(RealtimeCommand.subject(grant), grant.organizationId(), args.uuid("conversationId"),
                args.uuid("productId"), args.messageText("text"));
    }
}
