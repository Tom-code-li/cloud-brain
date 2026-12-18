package com.cloudbrain.ai.rag;

import com.cloudbrain.ai.core.entity.RagKnowledgeDocEntity;
import com.cloudbrain.ai.core.mapper.RagKnowledgeDocMapper;
import com.cloudbrain.common.core.api.R;
import com.cloudbrain.common.core.constants.DomainStatuses;
import com.cloudbrain.common.security.annotation.RequireRole;
import org.springframework.ai.document.Document;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Track E Exclusive Package: com.cloudbrain.ai.rag
 * Starter Spring AI RAG ETL Pipeline (DocumentReader -> TokenTextSplitter -> RedisVectorStore).
 */
@RestController
@RequestMapping("/api/ai/rag")
public class RagKnowledgeController {

    private final RagKnowledgeDocMapper docMapper;
    private final ObjectProvider<VectorStore> vectorStoreProvider;

    public RagKnowledgeController(RagKnowledgeDocMapper docMapper,
                                  ObjectProvider<VectorStore> vectorStoreProvider) {
        this.docMapper = docMapper;
        this.vectorStoreProvider = vectorStoreProvider;
    }

    @GetMapping("/docs")
    @RequireRole(DomainStatuses.RoleCode.SUPER_ADMIN)
    public R<List<RagKnowledgeDocEntity>> listDocs() {
        return R.ok(docMapper.selectList(null));
    }

    @PostMapping("/ingest-text")
    @RequireRole(DomainStatuses.RoleCode.SUPER_ADMIN)
    public R<RagKnowledgeDocEntity> ingestPlainText(@RequestBody Map<String, String> body) {
        String docName = body.getOrDefault("docName", "untitled.md");
        String category = body.getOrDefault("category", "PHARMACY");
        String content = body.getOrDefault("content", "");

        TokenTextSplitter splitter = new TokenTextSplitter();
        List<Document> chunks = splitter.apply(List.of(
                new Document(content, Map.of("docName", docName, "category", category))
        ));

        VectorStore store = vectorStoreProvider.getIfAvailable();
        if (store != null && !chunks.isEmpty()) {
            store.add(chunks);
        }

        RagKnowledgeDocEntity entity = new RagKnowledgeDocEntity();
        entity.setDocName(docName);
        entity.setCategory(category);
        entity.setChunkCount(chunks.size());
        entity.setIndexVersion("v1");
        entity.setStatus(store != null ? "INDEXED" : "PENDING_VECTOR_STORE");
        entity.setCreatedAt(LocalDateTime.now());
        entity.setUpdatedAt(LocalDateTime.now());
        docMapper.insert(entity);
        return R.ok(entity);
    }

    @GetMapping("/search")
    public R<List<Map<String, Object>>> search(@RequestParam String query,
                                               @RequestParam(defaultValue = "4") int topK) {
        VectorStore store = vectorStoreProvider.getIfAvailable();
        if (store == null) {
            return R.ok(List.of());
        }
        List<Document> docs = store.similaritySearch(SearchRequest.builder().query(query).topK(topK).build());
        return R.ok(docs.stream().map(d -> Map.<String, Object>of(
                "content", d.getText() == null ? "" : d.getText(),
                "metadata", d.getMetadata()
        )).toList());
    }
}
