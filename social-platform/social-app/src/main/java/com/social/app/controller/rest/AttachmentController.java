package com.social.app.controller.rest;

import com.social.app.service.AttachmentService;
import com.social.app.service.PostService;
import com.social.core.dto.AttachmentDto;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

@RestController
@RequestMapping("/api/attachments")
public class AttachmentController {

    private final AttachmentService attachmentService;
    private final PostService postService;

    public AttachmentController(AttachmentService attachmentService, PostService postService) {
        this.attachmentService = attachmentService;
        this.postService = postService;
    }

    @PostMapping("/upload")
    public ResponseEntity<AttachmentDto> upload(@RequestParam("file") MultipartFile file,
                                                Authentication auth) throws IOException {
        long userId = (Long) auth.getPrincipal();
        var entity = attachmentService.upload(userId, file);
        return ResponseEntity.ok(attachmentService.toDto(entity));
    }

    @GetMapping("/{id}")
    public ResponseEntity<AttachmentDto> getAttachment(@PathVariable long id, Authentication auth) {
        Long viewer = auth != null ? (Long) auth.getPrincipal() : null;
        return attachmentService.getById(id)
                .filter(a -> postService.canViewAttachment(viewer, a.getId(), a.getOwnerId()))
                .map(attachmentService::toDto)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }
}
