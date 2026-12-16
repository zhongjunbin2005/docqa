package com.docqa.service;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;

@Component
public class DocumentParser {

    public String parse(MultipartFile file) {
        String filename = file.getOriginalFilename();
        String ext = extension(filename);
        try (InputStream in = file.getInputStream()) {
            if (".pdf".equals(ext)) {
                return parsePdf(in);
            }
            if (".docx".equals(ext)) {
                return parseDocx(in);
            }
            throw new IllegalArgumentException("不支持的文件类型，仅支持 PDF 和 DOCX");
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("文件解析失败", e);
        }
    }

    private String parsePdf(InputStream in) throws Exception {
        try (PDDocument document = Loader.loadPDF(in.readAllBytes())) {
            return new PDFTextStripper().getText(document);
        }
    }

    private String parseDocx(InputStream in) throws Exception {
        try (XWPFDocument document = new XWPFDocument(in);
             XWPFWordExtractor extractor = new XWPFWordExtractor(document)) {
            return extractor.getText();
        }
    }

    private String extension(String filename) {
        if (filename == null) {
            return "";
        }
        int dot = filename.lastIndexOf('.');
        if (dot < 0) {
            return "";
        }
        return filename.substring(dot).toLowerCase();
    }
}
