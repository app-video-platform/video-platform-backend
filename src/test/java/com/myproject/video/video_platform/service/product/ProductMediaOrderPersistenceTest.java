package com.myproject.video.video_platform.service.product;

import com.myproject.video.video_platform.entity.products.ProductMedia;
import com.myproject.video.video_platform.entity.products.course.CourseProduct;
import com.myproject.video.video_platform.entity.user.User;
import com.myproject.video.video_platform.repository.products.ProductMediaRepository;
import com.myproject.video.video_platform.repository.products.ProductRepository;
import com.myproject.video.video_platform.service.digitalocean.SpacesS3Service;
import com.myproject.video.video_platform.exception.product.ProductMediaException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest
@ActiveProfiles("test")
class ProductMediaOrderPersistenceTest {
    @Autowired ProductMediaService service;
    @Autowired ProductMediaRepository media;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactions;
    @MockBean ProductRepository products;
    @MockBean ProductAuthorizationService authorization;
    @MockBean SpacesS3Service spaces;
    CourseProduct product;
    List<UUID> initial;

    @BeforeEach
    void setup() {
        product = new CourseProduct(); product.setId(UUID.randomUUID());
        User owner = new User(); owner.setUserId(UUID.randomUUID()); product.setUser(owner);
        when(products.findById(product.getId())).thenReturn(Optional.of(product));
        initial = new ArrayList<>();
        for (int i=0;i<3;i++) {
            ProductMedia item = new ProductMedia(); item.setProductId(product.getId());
            item.setKind(ProductMedia.Kind.GALLERY_IMAGE); item.setObjectKey(UUID.randomUUID().toString());
            item.setCdnUrl("https://cdn.example.test/synthetic"); item.setFileName("synthetic.png");
            item.setMimeType("image/png"); item.setSize(1); item.setGalleryPosition(i); item.setStatus(ProductMedia.Status.READY);
            initial.add(media.saveAndFlush(item).getId());
        }
    }

    List<UUID> savedOrder() {
        var rows = media.findAllByProductIdAndKindOrderByGalleryPositionAsc(product.getId(),ProductMedia.Kind.GALLERY_IMAGE);
        for(int i=0;i<rows.size();i++) assertEquals(i,rows.get(i).getGalleryPosition());
        return rows.stream().map(ProductMedia::getId).toList();
    }

    @Test
    void swapsAndPostRemovalPermutationsPreserveMediaAndConstraints() {
        var reverse=List.of(initial.get(2),initial.get(1),initial.get(0));
        service.reorder(product.getId(),reverse); assertEquals(reverse,savedOrder());
        service.reorder(product.getId(),initial); assertEquals(initial,savedOrder());
        verifyNoInteractions(spaces);
        assertThrows(ProductMediaException.class,()->service.reorder(product.getId(),List.of(initial.get(0),initial.get(0),initial.get(2))));
        assertEquals(initial,savedOrder());
        service.removeGallery(product.getId(),initial.get(1));
        var remaining=List.of(initial.get(2),initial.get(0));
        service.reorder(product.getId(),remaining); assertEquals(remaining,savedOrder());
    }

    @Test
    void rolledBackCleanupPreservesObjectsAndCommitDeletesThem() {
        var transaction = new org.springframework.transaction.support.TransactionTemplate(transactions);
        transaction.execute(status -> {
            service.removeAll(product.getId());
            verifyNoInteractions(spaces);
            status.setRollbackOnly();
            return null;
        });
        assertEquals(initial,savedOrder());
        verifyNoInteractions(spaces);
        service.removeAll(product.getId());
        assertTrue(savedOrder().isEmpty());
        verify(spaces,times(3)).delete(anyString());
    }

    @Test
    void overlappingEquivalentSwapsBothCommit() throws Exception {
        var order=List.of(initial.get(1),initial.get(0),initial.get(2));
        var start=new CountDownLatch(1);
        var pool=Executors.newFixedThreadPool(2);
        try {
            Callable<Void> action=()->{start.await();service.reorder(product.getId(),order);return null;};
            var first=pool.submit(action);var second=pool.submit(action);start.countDown();
            first.get(30,TimeUnit.SECONDS);second.get(30,TimeUnit.SECONDS);
            assertEquals(order,savedOrder());verifyNoInteractions(spaces);
        } finally { pool.shutdownNow(); }
    }
}
