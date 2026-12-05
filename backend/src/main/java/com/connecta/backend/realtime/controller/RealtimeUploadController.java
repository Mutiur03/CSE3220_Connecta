package com.connecta.backend.realtime.controller;

import com.connecta.backend.inbox.service.AttachmentUpload;
import com.connecta.backend.realtime.service.PendingUploads;
import com.connecta.backend.realtime.service.UploadNotFoundException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.io.IOException;
import java.io.UncheckedIOException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Role rule: public URL, because the slot id is the credential. It is a 24-byte random value that the socket command
 * {@code attachments.upload-slot} gave one member for one conversation; it expires in minutes and takes one file.
 * The file is checked and sent only by the socket send that names the slot, as that member.
 */
@RestController
@Tag(name = "Realtime", description = "Files for replies sent over the live inbox WebSocket")
@RequestMapping("/api/realtime/uploads")
@RequiredArgsConstructor
public class RealtimeUploadController {

    private final PendingUploads uploads;

    @Operation(summary = "Put the file, multipart field 'file', into an upload slot from the socket")
    @ApiResponse(responseCode = "204", description = "Held until the socket send names the slot, or it expires")
    @ApiResponse(responseCode = "404", description = "Unknown, expired or already filled slot")
    @ApiResponse(responseCode = "413", description = "The file is larger than the multipart limit")
    @PutMapping(value = "/{uploadId}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void put(@PathVariable String uploadId, @RequestParam("file") MultipartFile file) {
        AttachmentUpload upload = new AttachmentUpload(bytesOf(file), file.getContentType(),
                file.getOriginalFilename());
        if (!uploads.fill(uploadId, upload)) {
            throw new UploadNotFoundException();
        }
    }

    /** A read failure of the buffered upload is a server fault, answered as a generic 500 by the global handler. */
    private static byte[] bytesOf(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
