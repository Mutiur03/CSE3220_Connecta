package com.connecta.backend.share.service;

import com.connecta.backend.file.service.exception.PublicBaseUrlMissingException;
import com.connecta.backend.inbox.domain.AttachmentKind;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.dto.MessageResponse;
import com.connecta.backend.inbox.service.outbound.exception.AttachmentTooLargeException;
import com.connecta.backend.inbox.service.outbound.AttachmentUpload;
import com.connecta.backend.inbox.service.conversation.ConversationDetailService;
import com.connecta.backend.inbox.service.outbound.exception.EmptyAttachmentException;
import com.connecta.backend.inbox.service.outbound.OutgoingAttachmentService;
import com.connecta.backend.inbox.service.outbound.OutgoingMessageService;
import com.connecta.backend.inbox.service.outbound.exception.UnsupportedAttachmentTypeException;
import com.connecta.backend.meta.service.channel.AttachmentChannelClientFactory;
import com.connecta.backend.meta.service.channel.exception.UnsupportedAttachmentException;
import com.connecta.backend.product.dto.ProductImageResponse;
import com.connecta.backend.product.service.image.ProductImageContent;
import com.connecta.backend.product.service.image.exception.ProductImageNotFoundException;
import com.connecta.backend.product.service.image.ProductImageService;
import com.connecta.backend.product.service.ProductService;
import com.connecta.backend.share.dto.ProductShareResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class ProductShareService {
    private final ConversationDetailService conversations;
    private final ProductService products;
    private final ProductImageService images;
    private final AttachmentChannelClientFactory attachmentChannels;
    private final OutgoingAttachmentService outgoingAttachments;
    private final OutgoingMessageService outgoingMessages;

    public ProductShareResponse share(String subject, UUID organizationId, UUID conversationId, UUID productId,
            String text) {
        Conversation conversation = conversations.find(subject, organizationId, conversationId);
        products.get(subject, organizationId, productId);
        List<MessageResponse> sent = new ArrayList<>();
        if (attachmentChannels.forChannel(conversation.getChannel()).supports(AttachmentKind.IMAGE)) {
            sendFirstImage(subject, organizationId, conversationId, productId).ifPresent(sent::add);
        }
        sent.add(outgoingMessages.send(subject, organizationId, conversationId, text));
        return new ProductShareResponse(sent);
    }

    private Optional<MessageResponse> sendFirstImage(String subject, UUID organizationId, UUID conversationId,
            UUID productId) {
        Optional<ProductImageResponse> first = images.list(subject, organizationId, productId).stream().findFirst();
        if (first.isEmpty()) {
            return Optional.empty();
        }
        try {
            ProductImageContent image = images.content(subject, organizationId, productId, first.get().id());
            return Optional.of(outgoingAttachments.send(subject, organizationId, conversationId,
                    new AttachmentUpload(image.bytes(), image.contentType(), null)));
        } catch (ProductImageNotFoundException | EmptyAttachmentException | AttachmentTooLargeException
                | UnsupportedAttachmentTypeException | UnsupportedAttachmentException
                | PublicBaseUrlMissingException notSent) {
            log.warn("The product image was not sent, sending the text only: {}", notSent.getClass().getSimpleName());
            return Optional.empty();
        }
    }
}
