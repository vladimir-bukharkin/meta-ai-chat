package com.metachat.web;

import com.metachat.artifact.api.Artifacts;
import com.metachat.dialog.api.Dialogs;
import com.metachat.identity.api.Users;
import com.metachat.shared.DialogId;
import com.metachat.shared.UserId;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;

@RestController
@RequestMapping("/api/artifacts")
@RequiredArgsConstructor
public class ArtifactController {

    private final Artifacts artifacts;
    private final Dialogs dialogs;
    private final Users users;

    @GetMapping("/{id}/download")
    public ResponseEntity<byte[]> download(Authentication auth, @PathVariable String id) {
        Artifacts.ArtifactView meta = artifacts.meta(id);
        UserId userId = new UserId(users.resolve(auth).id());
        dialogs.get(userId, new DialogId(meta.dialogId())); // владение (IDOR)
        Artifacts.ArtifactContent content = artifacts.download(id);
        // MIME приходит от агента и может быть синтаксически невалидным — не роняем отдачу файла.
        MediaType mediaType;
        try {
            mediaType = MediaType.parseMediaType(content.mime());
        } catch (InvalidMediaTypeException ex) {
            mediaType = MediaType.APPLICATION_OCTET_STREAM;
        }
        // RFC 6266/5987: имя файла агентское (кавычки, кириллица, управляющие символы) — кодирует builder, не конкатенация.
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(content.filename(), StandardCharsets.UTF_8).build().toString())
                .contentType(mediaType)
                .body(content.bytes());
    }
}