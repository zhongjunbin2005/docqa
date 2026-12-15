package com.docqa.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.docqa.context.UserContext;
import com.docqa.mapper.KbChunkMapper;
import com.docqa.mapper.KbDocumentMapper;
import com.docqa.model.KbChunk;
import com.docqa.model.KbDocument;
import com.docqa.model.User;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

@Service
public class DocumentService {

    private final EmbeddingModel embeddingModel;
    private final KbDocumentMapper documentMapper;
    private final KbChunkMapper chunkMapper;
    private final ObjectMapper objectMapper;

    public DocumentService(EmbeddingModel embeddingModel, KbDocumentMapper documentMapper,
                           KbChunkMapper chunkMapper, ObjectMapper objectMapper) {
        this.embeddingModel = embeddingModel;
        this.documentMapper = documentMapper;
        this.chunkMapper = chunkMapper;
        this.objectMapper = objectMapper;
    }

    public int upload(String content) {
        chunkMapper.delete(null);
        documentMapper.delete(null);

        KbDocument document = new KbDocument();
        document.setTitle("uploaded document");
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
        float[] questionVector = embeddingModel.embed(question);
        List<KbChunk> chunks = chunksOfCurrentDept();
        List<ScoredChunk> scored = new ArrayList<>();
        for (KbChunk chunk : chunks) {
            float[] vector = fromJson(chunk.getVector());
            double similarity = cosine(questionVector, vector);
            scored.add(new ScoredChunk(chunk.getContent(), similarity));
        }
        scored.sort(Comparator.comparingDouble(ScoredChunk::getScore).reversed());
        List<String> result = new ArrayList<>();
        int limit = Math.min(topK, scored.size());
        for (int i = 0; i < limit; i++) {
            ScoredChunk item = scored.get(i);
            if (item.getScore() > 0.3) {
                result.add(item.getText());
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
        private final String text;
        private final double score;

        ScoredChunk(String text, double score) {
            this.text = text;
            this.score = score;
        }

        String getText() {
            return text;
        }

        double getScore() {
            return score;
        }
    }
}
