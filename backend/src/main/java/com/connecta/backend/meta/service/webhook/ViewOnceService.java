package com.connecta.backend.meta.service.webhook;

import com.connecta.backend.config.ViewOnceProperties;
import com.connecta.backend.inbox.domain.AttachmentKind;
import com.connecta.backend.inbox.service.media.DisappearingPhotoService;
import com.connecta.backend.meta.repository.MetaViewOnceMarkRepository;
import java.time.Clock;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class ViewOnceService {
    private final MetaViewOnceMarkRepository marks;
    private final DisappearingPhotoService stored;
    private final ViewOnceProperties properties;
    private final Clock clock;

    @Transactional
    public void recordIfEcho(NormalizedMessage message) {
        if (message.isDisappearingEcho()) {
            marks.record(message.sentAt().toEpochMilli(), clock.instant());
        }
    }

    @Transactional(readOnly = true)
    public NormalizedMessage forStorage(NormalizedMessage message) {
        if (properties.hide() && isReceivedPhoto(message) && marks.existsById(message.sentAt().toEpochMilli())) {
            return message.asDisappearing();
        }
        return message;
    }

    @Transactional
    public void hideStoredPhoto(UUID organizationId, NormalizedMessage message) {
        if (properties.hide() && message.isDisappearingEcho()) {
            int converted = stored.convert(organizationId, message.sentAt());
            if (converted > 0) {
                log.info("Converted {} stored view-once photo(s) to a note", converted);
            }
        }
    }

    @Transactional
    public int deleteExpiredMarks() {
        return marks.deleteCreatedBefore(clock.instant().minus(properties.markTtl()));
    }

    private static boolean isReceivedPhoto(NormalizedMessage message) {
        return message.direction() == NormalizedMessage.Direction.INBOUND && !message.disappearing()
                && message.attachments().stream().anyMatch(a -> a.kind() == AttachmentKind.IMAGE);
    }
}
