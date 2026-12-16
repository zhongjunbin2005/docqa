package com.docqa.controller;

import com.docqa.service.DocumentService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/document")
public class DocumentController {

    private final DocumentService documentService;

    public DocumentController(DocumentService documentService) {
        this.documentService = documentService;
    }

    @PostMapping("/upload")
    public int upload(@RequestBody String content) {
        return documentService.upload(content);
    }

    @PostMapping("/upload-file")
    public int uploadFile(@RequestPart("file") MultipartFile file) {
        return documentService.uploadFile(file);
    }

    @GetMapping("/chunks")
    public List<String> chunks() {
        return documentService.getChunks();
    }
}
