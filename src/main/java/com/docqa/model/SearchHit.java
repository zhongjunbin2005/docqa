package com.docqa.model;

public class SearchHit {

    private String docTitle;
    private String content;
    private double score;

    public SearchHit(String docTitle, String content, double score) {
        this.docTitle = docTitle;
        this.content = content;
        this.score = score;
    }

    public String getDocTitle() {
        return docTitle;
    }

    public String getContent() {
        return content;
    }

    public double getScore() {
        return score;
    }
}
