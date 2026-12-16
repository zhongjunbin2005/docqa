package com.docqa.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.docqa.context.UserContext;
import com.docqa.mapper.KbChunkMapper;
import com.docqa.mapper.KbDocumentMapper;
import com.docqa.model.KbChunk;
import com.docqa.model.KbDocument;
import com.docqa.model.SearchHit;
import com.docqa.model.User;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class DocumentService {

    private final EmbeddingModel embeddingModel;
    private final KbDocumentMapper documentMapper;
    private final KbChunkMapper chunkMapper;
    private final ObjectMapper objectMapper;
    private final DocumentParser documentParser;

    public DocumentService(EmbeddingModel embeddingModel, KbDocumentMapper documentMapper,
                           KbChunkMapper chunkMapper, ObjectMapper objectMapper,
                           DocumentParser documentParser) {
        this.embeddingModel = embeddingModel;
        this.documentMapper = documentMapper;
        this.chunkMapper = chunkMapper;
        this.objectMapper = objectMapper;
        this.documentParser = documentParser;
    }

    public int upload(String content) {
        return save("uploaded document", content);
    }

    public int uploadFile(MultipartFile file) {
        String text = documentParser.parse(file);
        String title = file.getOriginalFilename();
        return save(title, text);
    }

    private int save(String title, String content) {
        KbDocument document = new KbDocument();
        document.setTitle(title);
        document.setDept(currentDept());
        document.setContent(content);
        documentMapper.insert(document);

        int size = 200;
        int count = 0;
        for (int i = 0; i < content.length(); i += size) {
            int end = Math.min(i + size, content.length());
            String text = content.substring(i, end);
            float[] vector = embeddingModel.embed(text);
            KbChunk chunk = new KbChunk();
            chunk.setDocumentId(document.getId());
            chunk.setChunkIndex(count);
            chunk.setContent(text);
            chunk.setVector(toJson(vector));
            chunkMapper.insert(chunk);
            count++;
        }
        return count;
    }

    public List<String> getChunks() {
        List<KbChunk> chunks = chunksOfCurrentDept();
        List<String> result = new ArrayList<>();
        for (KbChunk chunk : chunks) {
            result.add(chunk.getContent());
        }
        return result;
    }

    public List<String> search(String question, int topK) {
        List<SearchHit> hits = searchHits(question, topK);
        List<String> result = new ArrayList<>();
        for (SearchHit hit : hits) {
            result.add(hit.getContent());
        }
        return result;
    }

    public List<SearchHit> searchHits(String question, int topK) {
        float[] questionVector = embeddingModel.embed(question);
        List<KbDocument> docs = documentMapper.selectList(
                new LambdaQueryWrapper<KbDocument>().eq(KbDocument::getDept, currentDept()));
        if (docs.isEmpty()) {
            return new ArrayList<>();
        }
        Map<Long, String> titleById = new HashMap<>();
        List<Long> docIds = new ArrayList<>();
        for (KbDocument doc : docs) {
            titleById.put(doc.getId(), doc.getTitle());
            docIds.add(doc.getId());
        }
        List<KbChunk> chunks = chunkMapper.selectList(
                new LambdaQueryWrapper<KbChunk>()
                        .in(KbChunk::getDocumentId, docIds)
                        .orderByAsc(KbChunk::getChunkIndex));

        List<ScoredChunk> scored = new ArrayList<>();
        for (KbChunk chunk : chunks) {
            float[] vector = fromJson(chunk.getVector());
            double similarity = cosine(questionVector, vector);
            String title = titleById.getOrDefault(chunk.getDocumentId(), "未知文档");
            scored.add(new ScoredChunk(title, chunk.getContent(), similarity));
        }
        scored.sort(Comparator.comparingDouble(ScoredChunk::getScore).reversed());

        List<SearchHit> result = new ArrayList<>();
        int limit = Math.min(topK, scored.size());
        for (int i = 0; i < limit; i++) {
            ScoredChunk item = scored.get(i);
            if (item.getScore() > 0.3) {
                result.add(new SearchHit(item.getDocTitle(), item.getText(), item.getScore()));
            }
        }
        return result;
    }

    private List<KbChunk> chunksOfCurrentDept() {
        List<KbDocument> docs = documentMapper.selectList(
                new LambdaQueryWrapper<KbDocument>().eq(KbDocument::getDept, currentDept()));
        List<Long> docIds = docs.stream().map(KbDocument::getId).collect(Collectors.toList());
        if (docIds.isEmpty()) {
            return new ArrayList<>();
        }
        return chunkMapper.selectList(
                new LambdaQueryWrapper<KbChunk>()
                        .in(KbChunk::getDocumentId, docIds)
                        .orderByAsc(KbChunk::getChunkIndex));
    }

    private String currentDept() {
        User user = UserContext.get();
        return user == null ? "default" : user.getDept();
    }

    private String toJson(float[] vector) {
        try {
            return objectMapper.writeValueAsString(vector);
        } catch (JsonProcessingException e) {
            throw new RuntimeException(e);
        }
    }

    private float[] fromJson(String json) {
        try {
            return objectMapper.readValue(json, float[].class);
        } catch (JsonProcessingException e) {
            throw new RuntimeException(e);
        }
    }

    private double cosine(float[] a, float[] b) {
        double dot = 0;
        double normA = 0;
        double normB = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            normA += a[i] * a[i];
            normB += b[i] * b[i];
        }
        if (normA == 0 || normB == 0) {
            return 0;
        }
        return dot / (Math.sqrt(normA) * Math.sqrt(normB));
    }

    private static class ScoredChunk {
        private final String docTitle;
        private final String text;
        private final double score;

        ScoredChunk(String docTitle, String text, double score) {
            this.docTitle = docTitle;
            this.text = text;
            this.score = score;
        }

        String getDocTitle() {
            return docTitle;
        }

        String getText() {
            return text;
        }

        double getScore() {
            return score;
        }
    }
}
