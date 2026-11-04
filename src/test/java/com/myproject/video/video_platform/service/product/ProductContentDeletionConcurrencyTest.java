package com.myproject.video.video_platform.service.product;

import com.myproject.video.video_platform.common.enums.products.ProductStatus;
import com.myproject.video.video_platform.common.enums.products.ProductType;
import com.myproject.video.video_platform.common.enums.products.course.LessonType;
import com.myproject.video.video_platform.entity.products.course.*;
import com.myproject.video.video_platform.entity.user.User;
import com.myproject.video.video_platform.exception.product.ProductPublicationValidationException;
import com.myproject.video.video_platform.repository.auth.UserRepository;
import com.myproject.video.video_platform.repository.products.course.*;
import com.myproject.video.video_platform.service.product.course.CourseLessonService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
class ProductContentDeletionConcurrencyTest {
    @Autowired UserRepository users;
    @Autowired CourseProductRepository courses;
    @Autowired CourseLessonRepository lessons;
    @Autowired CourseLessonService service;
    @Autowired PlatformTransactionManager transactions;
    // Authorization is tested at the API boundary in ProductControllerIntegrationTest.
    @MockBean ProductAuthorizationService authorization;

    @Test
    void simultaneousRemovalsRetainOneLessonInPublishedCourse() throws Exception {
        User owner = new User(); owner.setUserId(UUID.randomUUID());
        owner.setEmail("deletion-" + UUID.randomUUID() + "@example.test");
        owner.setPassword("synthetic"); owner.setEnabled(true);
        owner.setFirstName("Synthetic"); owner.setLastName("Fixture");
        owner = users.saveAndFlush(owner);
        CourseProduct course = new CourseProduct(); course.setUser(owner);
        course.setName("Concurrent deletion fixture"); course.setType(ProductType.COURSE);
        course.setStatus(ProductStatus.PUBLISHED); course.setPrice(java.math.BigDecimal.ZERO);
        CourseSection section = new CourseSection(); section.setCourse(course);
        section.setTitle("Required content"); section.setPosition(1);
        for (int i = 0; i < 2; i++) {
            CourseLesson lesson = new CourseLesson(); lesson.setSection(section);
            lesson.setTitle("Article " + i); lesson.setType(LessonType.ARTICLE);
            lesson.setContent("Synthetic article"); lesson.setPosition(i + 1);
            section.getLessons().add(lesson);
        }
        course.getSections().add(section); course = courses.saveAndFlush(course);
        UUID courseId = course.getId(); UUID sectionId = section.getId();
        List<UUID> ids = section.getLessons().stream().map(CourseLesson::getId).toList();
        var ready = new CountDownLatch(2); var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Boolean>> results = new ArrayList<>();
            for (UUID id : ids) results.add(pool.submit(() -> {
                ready.countDown(); assertTrue(start.await(10, TimeUnit.SECONDS));
                try {
                    service.deleteLesson(courseId.toString(), sectionId.toString(), id.toString());
                    return true;
                } catch (ProductPublicationValidationException expected) { return false; }
            }));
            assertTrue(ready.await(10, TimeUnit.SECONDS)); start.countDown();
            int deleted = 0;
            for (var result : results) if (result.get(30, TimeUnit.SECONDS)) deleted++;
            assertEquals(1, deleted);
            new TransactionTemplate(transactions).execute(status -> {
                CourseProduct persisted = courses.findById(courseId).orElseThrow();
                assertEquals(ProductStatus.PUBLISHED, persisted.getStatus());
                assertEquals(1, persisted.getSections().stream().mapToInt(s -> s.getLessons().size()).sum());
                return null;
            });
        } finally { start.countDown(); pool.shutdownNow(); }
    }
}
