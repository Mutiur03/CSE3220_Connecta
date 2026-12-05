package com.connecta.backend.realtime.service;

import com.connecta.backend.share.service.ProductSharePreviewService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** {@code {conversationId, productId}}: the text a share would send, as {@code GET .../product-shares/preview}. Any member. */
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
