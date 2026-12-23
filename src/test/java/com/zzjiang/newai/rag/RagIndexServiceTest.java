package com.zzjiang.newai.rag;

import com.zzjiang.newai.common.ApiException;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.output.Response;
import dev.langchain4j.rag.content.Content;
import dev.langchain4j.store.embedding.inmemory.InMemoryEmbeddingStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpStatus;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * 用户隔离 RAG 索引测试：懒加载、增量新增、内容哈希去重、按用户删除、失败回滚与持久化重载。
 */
class RagIndexServiceTest {

    @TempDir
    Path tempDir;

    private EmbeddingModel embeddingModel;
    private RagDocumentRepository repository;
    private List<RagDocument> documents;
    private AtomicLong ids;
    private Path storeDir;
    private RagIndexService service;

    @BeforeEach
    void setUp() {
        embeddingModel = mock(EmbeddingModel.class);
        repository = mock(RagDocumentRepository.class);
        documents = new ArrayList<>();
        ids = new AtomicLong(1);

        when(embeddingModel.embedAll(anyList())).thenAnswer(invocation -> {
            List<TextSegment> segments = invocation.getArgument(0);
            List<Embedding> embeddings = segments.stream()
                    .map(segment -> Embedding.from(new float[]{1f, 0f, 0f}))
                    .toList();
            return Response.from(embeddings);
        });
        when(repository.findByUserId(anyLong())).thenAnswer(invocation -> {
            long userId = invocation.getArgument(0);
            return documents.stream().filter(doc -> doc.userId() == userId).toList();
        });
        when(repository.countByUserId(anyLong())).thenAnswer(invocation -> {
            long userId = invocation.getArgument(0);
            return documents.stream().filter(doc -> doc.userId() == userId).count();
        });
        when(repository.findByUserIdAndHash(anyLong(), anyString())).thenAnswer(invocation -> {
            long userId = invocation.getArgument(0);
            String hash = invocation.getArgument(1);
            return documents.stream().filter(doc -> doc.userId() == userId && doc.contentHash().equals(hash)).findFirst();
        });
        when(repository.findByIdAndUserId(anyLong(), anyLong())).thenAnswer(invocation -> {
            long id = invocation.getArgument(0);
            long userId = invocation.getArgument(1);
            return documents.stream().filter(doc -> doc.id() == id && doc.userId() == userId).findFirst();
        });
        when(repository.save(anyLong(), anyString(), anyString(), anyString(), anyString()))
                .thenAnswer(invocation -> {
                    RagDocument doc = new RagDocument(ids.getAndIncrement(), invocation.getArgument(0),
                            invocation.getArgument(1), invocation.getArgument(2), invocation.getArgument(3),
                            invocation.getArgument(4), 1, LocalDateTime.now());
                    documents.add(doc);
                    return doc;
                });
        when(repository.deleteByIdAndUserId(anyLong(), anyLong())).thenAnswer(invocation -> {
            long id = invocation.getArgument(0);
            long userId = invocation.getArgument(1);
            return documents.removeIf(doc -> doc.id() == id && doc.userId() == userId);
        });

        storeDir = tempDir.resolve("rag");
        service = new RagIndexService(embeddingModel, repository, storeDir.toString(), 5, 0.75, false);
    }

    @Test
    void buildsPerUserIndexPersistsAndReloads() {
        var store = service.ensureStore(1L);

        assertFalse(store.isEmpty(), "应加载内置 docs 构建用户索引");
        assertTrue(Files.exists(storeDir.resolve("user-1.json")));
        assertEquals(store.size(), InMemoryEmbeddingStore.fromFile(storeDir.resolve("user-1.json")).size());
        assertTrue(service.status(1L).indexed());
        assertTrue(service.status(1L).segments() > 0);

        List<Content> results = service.retrieve(1L, "ubuntu");
        assertFalse(results.isEmpty());

        // 新实例复用持久化文件，不再调用 Embedding 接口
        EmbeddingModel freshModel = mock(EmbeddingModel.class);
        RagIndexService reloaded = new RagIndexService(freshModel, repository, storeDir.toString(), 5, 0.75, false);
        assertFalse(reloaded.ensureStore(1L).isEmpty());
        verifyNoInteractions(freshModel);
    }

    @Test
    void addDocumentIsIncrementalAndDeduplicates() {
        service.ensureStore(1L);
        int baseSegments = service.ensureStore(1L).size();
        int callsBefore = mockingDetails(embeddingModel).getInvocations().size();

        RagDocument saved = service.addDocument(1L, "并发笔记", "upload:notes.md",
                "Java 并发编程的核心是线程安全、锁与内存可见性。");
        int callsAfter = mockingDetails(embeddingModel).getInvocations().size();

        assertEquals(1, documents.size());
        assertEquals(saved.id(), documents.get(0).id());
        assertTrue(callsAfter > callsBefore);
        assertTrue(service.ensureStore(1L).size() > baseSegments);
        assertEquals(service.ensureStore(1L).size(), InMemoryEmbeddingStore.fromFile(storeDir.resolve("user-1.json")).size());

        ApiException duplicate = assertThrows(ApiException.class,
                () -> service.addDocument(1L, "重复文档", "upload:dup.md", "Java 并发编程的核心是线程安全、锁与内存可见性。"));
        assertEquals(HttpStatus.CONFLICT, duplicate.getStatus());

        service.deleteDocument(1L, saved.id());
        assertTrue(documents.isEmpty());
        assertEquals(baseSegments, service.ensureStore(1L).size());
    }

    @Test
    void isolatesKnowledgeBaseBetweenUsers() {
        RagDocument saved = service.addDocument(1L, "私有资料", "upload:secret.md", "unique-secret-content-42");

        assertFalse(service.retrieve(1L, "unique-secret-content-42").isEmpty());
        List<Content> otherUserResults = service.retrieve(2L, "unique-secret-content-42");
        assertTrue(otherUserResults.stream().noneMatch(content -> content.textSegment().text().contains("unique-secret-content-42")));

        ApiException notFound = assertThrows(ApiException.class, () -> service.deleteDocument(2L, saved.id()));
        assertEquals(HttpStatus.NOT_FOUND, notFound.getStatus());
        assertEquals(1, documents.size());
    }

    @Test
    void rollsBackDocumentWhenEmbeddingFails() {
        service.ensureStore(1L);
        int baseSegments = service.ensureStore(1L).size();
        when(embeddingModel.embedAll(anyList())).thenThrow(new RuntimeException("embed down"));

        ApiException error = assertThrows(ApiException.class,
                () -> service.addDocument(1L, "失败文档", "upload:bad.md", "这段内容无法向量化"));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, error.getStatus());
        assertTrue(documents.isEmpty(), "向量化失败时应回滚数据库文档");
        assertEquals(baseSegments, service.ensureStore(1L).size(), "失败后不应残留该文档片段");
        assertTrue(service.status(1L).lastError().contains("embed down"));
    }
}
