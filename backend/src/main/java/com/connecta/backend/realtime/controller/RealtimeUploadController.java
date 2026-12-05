package com.connecta.backend.realtime.controller;

import com.connecta.backend.inbox.service.outbound.AttachmentUpload;
import com.connecta.backend.realtime.service.command.PendingUploads;
import com.connecta.backend.realtime.service.command.exception.UploadNotFoundException;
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

    private static byte[] bytesOf(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
