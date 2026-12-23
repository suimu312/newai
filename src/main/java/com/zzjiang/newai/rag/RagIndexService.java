package com.zzjiang.newai.rag;

import com.zzjiang.newai.common.ApiException;
import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.document.loader.ClassPathDocumentLoader;
import dev.langchain4j.data.document.loader.FileSystemDocumentLoader;
import dev.langchain4j.data.document.splitter.DocumentByParagraphSplitter;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.rag.content.Content;
import dev.langchain4j.store.embedding.EmbeddingMatch;
import dev.langchain4j.store.embedding.EmbeddingSearchRequest;
import dev.langchain4j.store.embedding.EmbeddingSearchResult;
import dev.langchain4j.store.embedding.EmbeddingStoreIngestor;
import dev.langchain4j.store.embedding.inmemory.InMemoryEmbeddingStore;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static dev.langchain4j.store.embedding.filter.MetadataFilterBuilder.metadataKey;

/**
 * 按用户隔离的 RAG 索引服务：
 * - 每个正式用户独立一个 InMemoryEmbeddingStore 与持久化文件 data/rag/user-<userId>.json；
 * - 新增文档只对单个文档切分/向量化并追加，不再全量重建；删除文档按 document_id 元数据过滤删除片段；
 * - content_hash 做同用户内容去重，向量化失败自动回滚文档并清理该文档片段；
 * - 检索按 user_id 元数据过滤，游客没有个人知识库。
 */
@Slf4j
@Service
public class RagIndexService {

    private final EmbeddingModel embeddingModel;
    private final RagDocumentRepository documentRepository;
    private final Path storeDir;
    private final int maxResults;
    private final double minScore;
    private final boolean autoIndex;

    private final Map<Long, InMemoryEmbeddingStore<TextSegment>> stores = new ConcurrentHashMap<>();
    private final Object lock = new Object();
    private volatile LocalDateTime lastIndexedAt;
    private volatile String lastError;

    public RagIndexService(
            EmbeddingModel embeddingModel,
            RagDocumentRepository documentRepository,
            @Value("${app.rag.store-dir:data/rag}") String storeDir,
            @Value("${app.rag.max-results:5}") int maxResults,
            @Value("${app.rag.min-score:0.75}") double minScore,
            @Value("${app.rag.auto-index:true}") boolean autoIndex) {
        this.embeddingModel = embeddingModel;
        this.documentRepository = documentRepository;
        this.storeDir = Paths.get(storeDir);
        this.maxResults = maxResults;
        this.minScore = minScore;
        this.autoIndex = autoIndex;
    }

    @PostConstruct
    public void init() {
        if (!autoIndex) {
            log.info("RAG 自动索引已关闭（app.rag.auto-index=false）");
            return;
        }
        try {
            for (Long userId : documentRepository.findDistinctUserIds()) {
                try {
                    ensureStore(userId);
                } catch (RuntimeException e) {
                    lastError = rootMessage(e);
                    log.warn("RAG 启动加载用户 {} 索引失败（不影响应用启动）: {}", userId, lastError);
                }
            }
        } catch (Exception e) {
            lastError = rootMessage(e);
            log.warn("RAG 启动检查用户索引失败: {}", lastError);
        }
    }

    /**
     * 懒加载用户索引：优先读取持久化文件；不存在则加载内置 docs + 该用户数据库文档构建并落盘。
     */
    public InMemoryEmbeddingStore<TextSegment> ensureStore(long userId) {
        InMemoryEmbeddingStore<TextSegment> existing = stores.get(userId);
        if (existing != null) {
            return existing;
        }
        synchronized (lock) {
            existing = stores.get(userId);
            if (existing != null) {
                return existing;
            }
            Path file = storeFile(userId);
            InMemoryEmbeddingStore<TextSegment> store;
            if (Files.exists(file)) {
                try {
                    store = InMemoryEmbeddingStore.fromFile(file);
                } catch (Exception e) {
                    log.warn("RAG 用户 {} 索引文件损坏，将重新构建: {}", userId, e.getMessage());
                    store = buildFreshStore(userId);
                    persist(userId, store);
                }
            } else {
                store = buildFreshStore(userId);
                persist(userId, store);
            }
            stores.put(userId, store);
            lastIndexedAt = LocalDateTime.now();
            lastError = null;
            return store;
        }
    }

    private InMemoryEmbeddingStore<TextSegment> buildFreshStore(long userId) {
        InMemoryEmbeddingStore<TextSegment> store = new InMemoryEmbeddingStore<>();
        List<SourceDoc> sources = new ArrayList<>(loadClasspathSources());
        for (RagDocument doc : documentRepository.findByUserId(userId)) {
            sources.add(sourceOf(doc));
        }
        ingestSources(userId, store, sources);
        return store;
    }

    /**
     * 新增文档：只增量向量化当前文档，不再重建全部知识库。
     */
    public RagDocument addDocument(long userId, String title, String source, String content) {
        String cleanTitle = title == null ? "" : title.trim();
        String cleanContent = content == null ? "" : content.trim();
        if (cleanTitle.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "文档标题不能为空");
        }
        if (cleanTitle.length() > 200) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "文档标题最多 200 个字符");
        }
        if (cleanContent.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "文档内容不能为空");
        }
        if (cleanContent.length() > 100_000) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "文档内容最多 10 万个字符");
        }
        String cleanSource = source == null || source.isBlank() ? "upload" : source.trim();
        if (cleanSource.length() > 200) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "来源最多 200 个字符");
        }
        String hash = sha256(cleanContent);
        if (documentRepository.findByUserIdAndHash(userId, hash).isPresent()) {
            throw new ApiException(HttpStatus.CONFLICT, "相同内容的文档已存在，无需重复上传");
        }

        InMemoryEmbeddingStore<TextSegment> store;
        try {
            store = ensureStore(userId);
        } catch (RuntimeException e) {
            lastError = rootMessage(e);
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "加载用户索引失败：" + lastError);
        }

        RagDocument saved = documentRepository.save(userId, cleanTitle, cleanSource, cleanContent, hash);
        try {
            ingestSources(userId, store, List.of(sourceOf(saved)));
            persist(userId, store);
            lastIndexedAt = LocalDateTime.now();
            lastError = null;
            log.info("RAG 用户 {} 增量新增文档 id={}, title={}, 当前片段数={}", userId, saved.id(), cleanTitle, store.size());
            return saved;
        } catch (RuntimeException e) {
            lastError = rootMessage(e);
            documentRepository.deleteByIdAndUserId(saved.id(), userId);
            try {
                store.removeAll(documentFilter(userId, saved.id()));
                persist(userId, store);
            } catch (RuntimeException cleanupError) {
                log.warn("回滚 RAG 文档片段失败: {}", cleanupError.getMessage());
            }
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "向量化失败，已回滚文档：" + lastError);
        }
    }

    public boolean deleteDocument(long userId, long documentId) {
        if (documentRepository.findByIdAndUserId(documentId, userId).isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "文档不存在");
        }
        documentRepository.deleteByIdAndUserId(documentId, userId);
        InMemoryEmbeddingStore<TextSegment> store = stores.get(userId);
        if (store != null) {
            store.removeAll(documentFilter(userId, documentId));
            persist(userId, store);
            lastIndexedAt = LocalDateTime.now();
        }
        return true;
    }

    public void reindex(long userId) {
        synchronized (lock) {
            try {
                stores.remove(userId);
                Files.deleteIfExists(storeFile(userId));
                ensureStore(userId);
            } catch (RuntimeException e) {
                lastError = rootMessage(e);
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "重建索引失败：" + lastError);
            } catch (IOException e) {
                lastError = e.getMessage();
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "重建索引失败：" + lastError);
            }
        }
    }

    /**
     * 按用户检索个人知识库：向量检索阶段附加 user_id 过滤，游客或未登录用户返回空结果。
     */
    public List<Content> retrieve(long userId, String queryText) {
        return retrieve(userId, queryText, maxResults);
    }

    /**
     * 指定 topK 检索，供评测对比不同检索参数使用。
     */
    public List<Content> retrieve(long userId, String queryText, int topK) {
        if (userId <= 0 || queryText == null || queryText.isBlank()) {
            return List.of();
        }
        try {
            InMemoryEmbeddingStore<TextSegment> store = ensureStore(userId);
            if (store.isEmpty()) {
                return List.of();
            }
            Embedding queryEmbedding = embeddingModel.embedAll(List.of(TextSegment.from(queryText))).content().get(0);
            EmbeddingSearchRequest request = EmbeddingSearchRequest.builder()
                    .queryEmbedding(queryEmbedding)
                    .maxResults(Math.max(1, topK))
                    .minScore(minScore)
                    .filter(metadataKey("user_id").isEqualTo(userId))
                    .build();
            EmbeddingSearchResult<TextSegment> result = store.search(request);
            return result.matches().stream()
                    .map(EmbeddingMatch::embedded)
                    .map(Content::from)
                    .toList();
        } catch (RuntimeException e) {
            lastError = rootMessage(e);
            log.warn("RAG 用户 {} 检索失败: {}", userId, lastError);
            return List.of();
        }
    }

    public List<RagDocument> listDocuments(long userId) {
        return documentRepository.findByUserId(userId);
    }

    public RagStatus status(long userId) {
        InMemoryEmbeddingStore<TextSegment> store = stores.get(userId);
        return new RagStatus(
                store != null && !store.isEmpty(),
                store == null ? 0 : store.size(),
                documentRepository.countByUserId(userId),
                storeFile(userId).toAbsolutePath().toString(),
                lastIndexedAt == null ? null : lastIndexedAt.toString(),
                lastError);
    }

    private void ingestSources(long userId, InMemoryEmbeddingStore<TextSegment> store, List<SourceDoc> sources) {
        for (SourceDoc source : sources) {
            if (source.content() == null || source.content().isBlank()) {
                continue;
            }
            AtomicInteger chunkCounter = new AtomicInteger();
            EmbeddingStoreIngestor ingestor = EmbeddingStoreIngestor.builder()
                    .documentSplitter(new DocumentByParagraphSplitter(1000, 200))
                    .textSegmentTransformer(segment -> {
                        Metadata metadata = new Metadata();
                        metadata.put("file_name", source.fileName());
                        metadata.put("user_id", userId);
                        metadata.put("document_id", source.documentId());
                        metadata.put("chunk_id", chunkCounter.incrementAndGet());
                        metadata.put("source", source.source());
                        metadata.put("version", source.version());
                        metadata.put("content_hash", source.contentHash());
                        return TextSegment.from(source.fileName() + "\n" + segment.text(), metadata);
                    })
                    .embeddingModel(embeddingModel)
                    .embeddingStore(store)
                    .build();
            ingestor.ingest(List.of(Document.from(source.content())));
        }
    }

    private List<SourceDoc> loadClasspathSources() {
        Path devPath = Paths.get("src/main/resources/docs");
        List<Document> docs = Files.exists(devPath)
                ? FileSystemDocumentLoader.loadDocuments(devPath)
                : ClassPathDocumentLoader.loadDocuments("docs");
        List<SourceDoc> sources = new ArrayList<>();
        for (Document doc : docs) {
            String fileName = doc.metadata().getString("file_name");
            if (fileName == null || fileName.isBlank()) {
                fileName = "builtin";
            }
            sources.add(new SourceDoc(fileName, doc.text(), "builtin:" + fileName, "classpath", "builtin", 1));
        }
        return sources;
    }

    private SourceDoc sourceOf(RagDocument doc) {
        return new SourceDoc("upload/" + doc.title(), doc.content(), String.valueOf(doc.id()),
                doc.source(), doc.contentHash(), doc.version());
    }

    private dev.langchain4j.store.embedding.filter.Filter documentFilter(long userId, long documentId) {
        return metadataKey("user_id").isEqualTo(userId)
                .and(metadataKey("document_id").isEqualTo(String.valueOf(documentId)));
    }

    private Path storeFile(long userId) {
        return storeDir.resolve("user-" + userId + ".json");
    }

    private void persist(long userId, InMemoryEmbeddingStore<TextSegment> store) {
        try {
            Path file = storeFile(userId).toAbsolutePath();
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            store.serializeToFile(file);
        } catch (IOException e) {
            throw new IllegalStateException("向量索引落盘失败: " + e.getMessage(), e);
        }
    }

    private static String sha256(String content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(content.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("计算文档哈希失败", e);
        }
    }

    private String rootMessage(Throwable throwable) {
        Throwable current = throwable;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        String message = current.getMessage();
        return message == null || message.isBlank() ? current.getClass().getSimpleName() : message;
    }

    private record SourceDoc(String fileName, String content, String documentId,
                             String source, String contentHash, int version) {
    }

    public record RagStatus(
            boolean indexed,
            int segments,
            long documents,
            String storePath,
            String lastIndexedAt,
            String lastError
    ) {
    }
}
