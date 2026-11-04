package com.myproject.video.video_platform.service;

import com.myproject.video.video_platform.common.enums.*;
import com.myproject.video.video_platform.dto.products.landing.ProductLandingPageDtos;
import com.myproject.video.video_platform.dto.storefront.StorefrontDtos;
import com.myproject.video.video_platform.entity.products.course.CourseProduct;
import com.myproject.video.video_platform.entity.user.User;
import com.myproject.video.video_platform.entity.user.Role;
import com.myproject.video.video_platform.repository.auth.UserRepository;
import com.myproject.video.video_platform.repository.products.ProductRepository;
import com.myproject.video.video_platform.service.user.CurrentUserService;
import com.myproject.video.video_platform.service.product.ProductAuthorizationService;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;
import static com.myproject.video.video_platform.common.enums.ProductLandingSection.*;

@SpringBootTest
@ActiveProfiles("test")
class PresentationOrderPersistenceTest {
    @Autowired StorefrontService storefront;
    @Autowired ProductLandingPageService landing;
    @Autowired JdbcTemplate jdbc;
    @Autowired EntityManagerFactory emf;
    @MockBean CurrentUserService currentUser;
    @MockBean UserRepository users;
    @MockBean ProductRepository products;
    @MockBean ProductAuthorizationService authorization;
    User owner;
    CourseProduct first;
    CourseProduct second;

    @BeforeEach
    void setup() {
        jdbc.execute("ALTER TABLE storefront_product_order ADD CONSTRAINT IF NOT EXISTS test_unique_storefront_element UNIQUE(storefront_config_id,product_id)");
        jdbc.execute("ALTER TABLE product_landing_section_order ADD CONSTRAINT IF NOT EXISTS test_unique_landing_element UNIQUE(config_id,section_id)");
        jdbc.execute("ALTER TABLE product_landing_visible_sections ADD CONSTRAINT IF NOT EXISTS test_unique_visible_element UNIQUE(config_id,section_id)");
        owner = new User();
        owner.setUserId(UUID.randomUUID()); owner.setEmail(owner.getUserId()+"@example.test");
        owner.setPassword("synthetic-unused-password"); owner.setFirstName("Synthetic"); owner.setLastName("Owner");
        var em = emf.createEntityManager();
        try {
            em.getTransaction().begin(); em.persist(owner); em.getTransaction().commit();
        } finally { em.close(); }
        owner.setRoles(Set.of(new Role(1L,"CREATOR")));
        first = new CourseProduct(); first.setId(UUID.randomUUID()); first.setUser(owner);
        second = new CourseProduct(); second.setId(UUID.randomUUID()); second.setUser(owner);
        when(currentUser.getCurrentUserId()).thenReturn(owner.getUserId());
        when(users.findById(owner.getUserId())).thenReturn(Optional.of(owner));
        when(products.findAllByUser(owner)).thenReturn(List.of(first,second));
        when(products.findById(first.getId())).thenReturn(Optional.of(first));
    }

    @Test
    void publicStorefrontOmitsMissingNamePartsWithoutUsingAccountEmail() {
        owner.setFirstName("  Synthetic  ");
        owner.setLastName(null);
        var creator = storefront.getPublicStorefront(owner.getUserId()).creator();
        assertEquals("Synthetic", creator.displayName());
        assertNull(creator.publicEmail());

        owner.setFirstName("   ");
        owner.setLastName(" Owner ");
        assertEquals("Owner", storefront.getPublicStorefront(owner.getUserId()).creator().displayName());
    }

    @Test
    void savedStorefrontOrderCanBeSwappedAndClearedWithUniqueConstraint() {
        var theme = new StorefrontDtos.Theme(StorefrontAppearance.DARK,"#ffbd41",StorefrontTypography.MODERN);
        var initial = List.of(first.getId().toString(),second.getId().toString());
        var reversed = List.of(second.getId().toString(),first.getId().toString());
        storefront.updateCreatorConfig(new StorefrontDtos.UpdateRequest(null,initial,theme));
        storefront.updateCreatorConfig(new StorefrontDtos.UpdateRequest(null,reversed,theme));
        assertEquals(reversed,storefront.getCreatorConfig().productOrderIds());
        storefront.updateCreatorConfig(new StorefrontDtos.UpdateRequest(null,initial,theme));
        assertEquals(initial,storefront.getCreatorConfig().productOrderIds());
        assertThrows(IllegalArgumentException.class,()->storefront.updateCreatorConfig(
                new StorefrontDtos.UpdateRequest(null,List.of(first.getId().toString(),first.getId().toString()),theme)));
        assertEquals(initial,storefront.getCreatorConfig().productOrderIds());
        storefront.updateCreatorConfig(new StorefrontDtos.UpdateRequest(null,List.of(),theme));
        assertTrue(storefront.getCreatorConfig().productOrderIds().isEmpty());
    }

    @Test
    void savedLandingAndVisibleOrdersCanBeSwappedWithoutDroppingConstraints() {
        for (var order : List.of(List.of(ABOUT,CONTENTS,CREATOR),List.of(CREATOR,ABOUT,CONTENTS),List.of(CONTENTS,CREATOR,ABOUT))) {
            landing.update(first.getId(),new ProductLandingPageDtos.UpdateRequest("Synthetic",ProductLandingHeroLayout.MEDIA_RIGHT,order,order));
            var reloaded = landing.getForManager(first.getId());
            assertEquals(order,reloaded.sectionOrder()); assertEquals(order,reloaded.visibleSections());
        }
        var before = landing.getForManager(first.getId());
        assertThrows(IllegalArgumentException.class,()->landing.update(first.getId(),new ProductLandingPageDtos.UpdateRequest(
                "Rejected",ProductLandingHeroLayout.MEDIA_LEFT,List.of(ABOUT),List.of(ABOUT,ABOUT,CREATOR))));
        assertEquals(before,landing.getForManager(first.getId()));
    }
}
