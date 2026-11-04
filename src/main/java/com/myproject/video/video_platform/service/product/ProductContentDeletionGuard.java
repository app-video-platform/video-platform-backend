package com.myproject.video.video_platform.service.product;

import com.myproject.video.video_platform.common.enums.products.ProductStatus;
import com.myproject.video.video_platform.entity.products.Product;
import com.myproject.video.video_platform.entity.products.course.CourseProduct;
import com.myproject.video.video_platform.entity.products.download.DownloadProduct;
import com.myproject.video.video_platform.exception.product.ProductPublicationValidationException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ProductContentDeletionGuard {
    public enum Removal { LESSON, FILE, SECTION }
    private final EntityManager entityManager;
    private final ProductAuthorizationService authorization;

    @Transactional(propagation = Propagation.MANDATORY)
    public void requireContentRemains(Product product, UUID removedId, Removal removal) {
        lockForMutation(product);
        if (product.getStatus() != ProductStatus.PUBLISHED) return;
        if (product instanceof CourseProduct) {
            if (removal == Removal.SECTION && remaining("CourseSection s", "s.course.id", "s.id", product.getId(), removedId) == 0) {
                reject("details.sections", "A Published Course must retain at least one section");
            }
            String excluded = removal == Removal.SECTION ? "l.section.id" : "l.id";
            if (remaining("CourseLesson l", "l.section.course.id", excluded, product.getId(), removedId) == 0) {
                reject("details.lessons", "A Published Course must retain at least one lesson");
            }
        } else if (product instanceof DownloadProduct) {
            String excluded = removal == Removal.SECTION ? "f.section.id" : "f.id";
            boolean hasFile = entityManager.createQuery("select f.path from FileDownloadProduct f where f.section.downloadProduct.id = :productId and "
                            + excluded + " <> :removedId", String.class)
                    .setParameter("productId", product.getId()).setParameter("removedId", removedId)
                    .getResultList().stream().anyMatch(path -> path != null && !path.isBlank());
            if (!hasFile) reject("details.files", "A Published Download must retain at least one confirmed file");
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void lockForMutation(Product product) {
        // Serialize removals on the concrete Product row; refreshing also avoids
        // checking a publication status read before another transaction committed.
        entityManager.refresh(product, LockModeType.PESSIMISTIC_WRITE);
        // Inheritance queries may use follow-on locking after fetching state.
        // Re-read under the held lock before evaluating publication status.
        entityManager.refresh(product);
        authorization.requireOwnerOrAdmin(product);
    }

    private long remaining(String entity, String parent, String excluded, UUID productId, UUID removedId) {
        return entityManager.createQuery("select count(*) from " + entity + " where " + parent + " = :productId and " + excluded + " <> :removedId", Long.class)
                .setParameter("productId", productId).setParameter("removedId", removedId).getSingleResult();
    }

    private void reject(String field, String message) {
        throw new ProductPublicationValidationException("Hide the Product before removing required content",Map.of(field, message));
    }
}
