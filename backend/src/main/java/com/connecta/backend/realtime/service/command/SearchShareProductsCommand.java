package com.connecta.backend.realtime.service.command;

import com.connecta.backend.realtime.service.session.RealtimeGrant;
import com.connecta.backend.share.service.ProductShareSearchService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class SearchShareProductsCommand implements RealtimeCommand {
    static final String NAME = "products.search";

    private final ProductShareSearchService search;

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public Object run(RealtimeGrant grant, CommandArgs args) {
        String q = args.optionalText("q");
        return search.search(RealtimeCommand.subject(grant), grant.organizationId(), args.uuid("conversationId"),
                q == null ? null : q.strip(), args.page(), args.size());
    }
}
