package com.connecta.backend.realtime.service.command;

import com.connecta.backend.realtime.service.session.RealtimeGrant;
import com.connecta.backend.share.service.ProductSharePreviewService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class PreviewProductShareCommand implements RealtimeCommand {
    static final String NAME = "products.preview";

    private final ProductSharePreviewService previews;

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public Object run(RealtimeGrant grant, CommandArgs args) {
        return previews.preview(RealtimeCommand.subject(grant), grant.organizationId(), args.uuid("conversationId"),
                args.uuid("productId"));
    }
}
