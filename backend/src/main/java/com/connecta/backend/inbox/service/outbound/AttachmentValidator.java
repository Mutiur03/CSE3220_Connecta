package com.connecta.backend.inbox.service.outbound;

import com.connecta.backend.config.AttachmentProperties;
import com.connecta.backend.inbox.service.outbound.exception.AttachmentTooLargeException;
import com.connecta.backend.inbox.service.outbound.exception.EmptyAttachmentException;
import com.connecta.backend.inbox.service.outbound.exception.UnsupportedAttachmentTypeException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class AttachmentValidator {
    private final AttachmentProperties limits;

    public AttachmentType validate(byte[] bytes, String declaredContentType) {
        if (bytes.length == 0) {
            throw new EmptyAttachmentException();
        }
        if (bytes.length > limits.maxBytes()) {
            throw new AttachmentTooLargeException(limits.maxBytes());
        }
        return AttachmentType.detect(declaredContentType, bytes)
                .orElseThrow(UnsupportedAttachmentTypeException::new);
    }
}
