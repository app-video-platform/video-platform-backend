package com.myproject.video.video_platform.controller.commerce;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.myproject.video.video_platform.common.enums.commerce.CommerceOrderStatus;
import com.myproject.video.video_platform.common.enums.commerce.PaymentAttemptStatus;
import com.myproject.video.video_platform.common.enums.commerce.PaymentEventType;
import com.myproject.video.video_platform.common.enums.commerce.PaymentProvider;
import com.myproject.video.video_platform.common.enums.entitlement.EntitlementSource;
import com.myproject.video.video_platform.common.enums.entitlement.EntitlementStatus;
import com.myproject.video.video_platform.common.enums.products.ProductStatus;
import com.myproject.video.video_platform.common.enums.products.ProductType;
import com.myproject.video.video_platform.common.enums.products.ProductBillingInterval;
import com.myproject.video.video_platform.common.enums.products.ProductCurrency;
import com.myproject.video.video_platform.common.enums.products.ProductPricingModel;
import com.myproject.video.video_platform.common.enums.user.UserRole;
import com.myproject.video.video_platform.entity.commerce.CommerceOrder;
import com.myproject.video.video_platform.entity.commerce.CommerceOrderItem;
import com.myproject.video.video_platform.entity.commerce.CommercePaymentAttempt;
import com.myproject.video.video_platform.entity.entitlement.ProductEntitlement;
import com.myproject.video.video_platform.entity.products.course.CourseProduct;
import com.myproject.video.video_platform.entity.products.membership.MembershipProduct;
import com.myproject.video.video_platform.entity.user.Role;
import com.myproject.video.video_platform.entity.user.User;
import com.myproject.video.video_platform.exception.commerce.CommerceException;
import com.myproject.video.video_platform.exception.product.UnsupportedProductOperationException;
import com.myproject.video.video_platform.repository.auth.RoleRepository;
import com.myproject.video.video_platform.repository.auth.UserRepository;
import com.myproject.video.video_platform.repository.commerce.CommerceOrderRepository;
import com.myproject.video.video_platform.repository.commerce.CommercePaymentAttemptRepository;
import com.myproject.video.video_platform.repository.commerce.CommercePaymentEventRepository;
import com.myproject.video.video_platform.repository.entitlement.ProductEntitlementRepository;
import com.myproject.video.video_platform.repository.products.ProductRepository;
import com.myproject.video.video_platform.repository.products.course.CourseProductRepository;
import com.myproject.video.video_platform.repository.products.membership.MembershipProductRepository;
import com.myproject.video.video_platform.service.commerce.CommercePaymentEventService;
import com.myproject.video.video_platform.service.commerce.payment.NormalizedPaymentEvent;
import com.myproject.video.video_platform.service.entitlement.ProductEntitlementService;
import com.myproject.video.video_platform.service.product.ProductService;
import com.myproject.video.video_platform.service.security.JwtProvider;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "app.commerce.fake.auto-success=true")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CommerceCheckoutIntegrationTest {

    private static final String CSRF = "commerce-test-csrf";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private JwtProvider jwtProvider;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private CourseProductRepository productRepository;
    @MockitoSpyBean
    private ProductRepository checkoutProducts;
    @Autowired
    private MembershipProductRepository membershipProductRepository;
    @Autowired
    private ProductEntitlementRepository entitlementRepository;
    @Autowired
    private ProductEntitlementService entitlementService;
    @Autowired
    private CommercePaymentEventRepository paymentEventRepository;
    @Autowired
    private CommercePaymentAttemptRepository paymentAttemptRepository;
    @Autowired
    private CommerceOrderRepository orderRepository;
    @Autowired
    private CommercePaymentEventService paymentEventService;
    @Autowired
    private ProductService productService;

    private Role userRole;
    private Role creatorRole;
    private Role adminRole;
    private User buyer;
    private User creator;
    private User admin;

    @BeforeEach
    void setUp() {
        cleanDatabase();

        userRole = roleRepository.save(new Role(null, UserRole.USER.name()));
        creatorRole = roleRepository.save(new Role(null, UserRole.CREATOR.name()));
        adminRole = roleRepository.save(new Role(null, UserRole.ADMIN.name()));
        buyer = persistUser("buyer@example.com", userRole);
        creator = persistUser("creator@example.com", creatorRole);
        admin = persistUser("admin@example.com", adminRole);
    }

    @AfterEach
    void tearDown() {
        cleanDatabase();
    }

    private void cleanDatabase() {
        paymentEventRepository.deleteAll();
        entitlementRepository.deleteAll();
        paymentAttemptRepository.deleteAll();
        orderRepository.deleteAll();
        membershipProductRepository.deleteAll();
        productRepository.deleteAll();
        userRepository.deleteAll();
        roleRepository.deleteAll();
    }

    @Test
    void fakePaymentCompletesIdempotentlyAndGrantsPurchaseEntitlements() throws Exception {
        CourseProduct first = createCourse(creator, "First", "19.99", ProductStatus.PUBLISHED);
        CourseProduct second = createCourse(creator, "Second", "10.00", ProductStatus.PUBLISHED);

        String response = createCheckout(List.of(first.getId(), second.getId()), "checkout-1")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PAID"))
                .andExpect(jsonPath("$.provider").value("FAKE"))
                .andExpect(jsonPath("$.currency").value("EUR"))
                .andExpect(jsonPath("$.totalMinor").value(2999))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andReturn().getResponse().getContentAsString();
        UUID orderId = UUID.fromString(objectMapper.readTree(response).get("orderId").asText());

        createCheckout(List.of(second.getId(), first.getId()), "checkout-1")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.orderId").value(orderId.toString()));

        assertEquals(1, paymentEventRepository.count());
        assertEquals("SUCCEEDED", paymentAttemptRepository.findByOrderId(orderId).orElseThrow().getStatus().name());

        simulate(orderId, "PAID")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"));
        simulate(orderId, "PAID")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"));

        List<ProductEntitlement> entitlements = entitlementRepository.findAll();
        assertEquals(2, entitlements.size());
        entitlements.forEach(entitlement -> {
            assertEquals("PURCHASE", entitlement.getSource().name());
            assertEquals(EntitlementStatus.ACTIVE, entitlement.getStatus());
            assertNotNull(entitlement.getPurchaseOrderItemId());
        });

        mockMvc.perform(get("/api/commerce/orders/{orderId}", orderId)
                        .cookie(authCookie(buyer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"));
    }

    @Test
    void fullRefundRevokesOnlyPurchaseAccess() throws Exception {
        CourseProduct product = createCourse(creator, "Refundable", "25.00", ProductStatus.PUBLISHED);
        CourseProduct granted = createCourse(creator, "Admin-granted", "8.00", ProductStatus.PUBLISHED);
        entitlementService.grant(buyer.getUserId(), granted, EntitlementSource.ADMIN_GRANT);
        UUID orderId = checkoutOrderId(product, "refund-checkout");

        simulate(orderId, "PAID").andExpect(status().isOk());
        simulate(orderId, "REFUNDED")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUNDED"));

        ProductEntitlement entitlement = entitlementRepository
                .findByUserUserIdAndProductId(buyer.getUserId(), product.getId()).orElseThrow();
        assertEquals(EntitlementStatus.REVOKED, entitlement.getStatus());
        assertNotNull(entitlement.getRevokedAt());
        ProductEntitlement adminGrant = entitlementRepository
                .findByUserUserIdAndProductId(buyer.getUserId(), granted.getId()).orElseThrow();
        assertEquals(EntitlementSource.ADMIN_GRANT, adminGrant.getSource());
        assertEquals(EntitlementStatus.ACTIVE, adminGrant.getStatus());
    }

    @Test
    void invalidCheckoutRulesAndIdempotencyConflictAreEnforced() throws Exception {
        User anotherCreator = persistUser("creator-two@example.com", creatorRole);
        CourseProduct first = createCourse(creator, "First", "12.00", ProductStatus.PUBLISHED);
        CourseProduct second = createCourse(anotherCreator, "Second", "8.00", ProductStatus.PUBLISHED);
        CourseProduct free = createCourse(creator, "Free", "0.00", ProductStatus.PUBLISHED);

        createCheckout(List.of(first.getId(), second.getId()), "mixed-creators")
                .andExpect(status().isUnprocessableEntity());
        createCheckout(List.of(free.getId()), "free-product")
                .andExpect(status().isUnprocessableEntity());
        createCheckout(List.of(first.getId(), first.getId()), "duplicate-product")
                .andExpect(status().isUnprocessableEntity());

        createCheckout(List.of(first.getId()), "reused-key")
                .andExpect(status().isCreated());
        createCheckout(List.of(second.getId()), "reused-key")
                .andExpect(status().isConflict());
    }

    @Test
    void membershipCannotEnterOneTimeCheckout() throws Exception {
        MembershipProduct membership = new MembershipProduct();
        membership.setName("Paid membership");
        membership.setDescription("Recurring");
        membership.setType(ProductType.MEMBERSHIP);
        membership.setStatus(ProductStatus.PUBLISHED);
        membership.setPrice(new BigDecimal("12.00"));
        membership.setPricingModel(ProductPricingModel.RECURRING);
        membership.setBillingInterval(ProductBillingInterval.MONTH);
        membership.setCurrency(ProductCurrency.EUR);
        membership.setUser(creator);
        membership = membershipProductRepository.save(membership);

        createCheckout(List.of(membership.getId()), "membership-checkout")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.message").value(
                        "Recurring and Membership Products cannot use one-time checkout"));
        assertEquals(0, entitlementRepository.count());
    }

    @Test
    void unrelatedUserCannotReadOrderAndPendingOrderBlocksProductDeletion() throws Exception {
        CourseProduct product = createCourse(creator, "Protected", "15.00", ProductStatus.PUBLISHED);
        UUID orderId = checkoutOrderId(product, "protected-checkout");
        User unrelated = persistUser("other@example.com", userRole);

        mockMvc.perform(get("/api/commerce/orders/{orderId}", orderId)
                        .cookie(authCookie(unrelated)))
                .andExpect(status().isForbidden());

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/products/{id}", product.getId())
                        .cookie(authCookie(creator), csrfCookie())
                        .header("X-XSRF-TOKEN", CSRF))
                .andExpect(status().isConflict());
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "excess precision, 1.234, 0.01",
            "item overflow, 92233720368547758.08, 0.01",
            "total overflow, 92233720368547758.07, 0.01"
    })
    void unsupportedPricesCannotCreateFinancialRecords(String variation, String firstPrice, String secondPrice)
            throws Exception {
        CourseProduct first = createCourse(creator, "First " + variation, "1.00", ProductStatus.PUBLISHED);
        CourseProduct second = createCourse(creator, "Second " + variation, "1.00", ProductStatus.PUBLISHED);
        List<UUID> ids = List.of(first.getId(), second.getId());
        // Supply the checkout service with values that ordinary Course writes cannot persist.
        first.setPrice(new BigDecimal(firstPrice));
        second.setPrice(new BigDecimal(secondPrice));
        doReturn(List.of(first, second)).when(checkoutProducts).findAllById(ids);

        createCheckout(ids, "unsupported-price").andExpect(status().isUnprocessableEntity());
        assertEquals(0, orderRepository.count());
        assertEquals(0, paymentAttemptRepository.count());
        assertEquals(0, paymentEventRepository.count());
        assertEquals(0, entitlementRepository.count());
    }

    @Test
    void verifiedEventsDeduplicateAndRejectMismatchedPaymentData() throws Exception {
        CourseProduct product = createCourse(creator, "Event boundary Course", "12.34", ProductStatus.PUBLISHED);
        CommerceOrder order = new CommerceOrder();
        order.setBuyer(buyer);
        order.setCreator(creator);
        order.setStatus(CommerceOrderStatus.PENDING);
        order.setCurrency("EUR");
        order.setSubtotalMinor(1234);
        order.setTotalMinor(1234);
        order.setExpiresAt(Instant.now().plusSeconds(300));
        order.setIdempotencyKey("verified-event-boundary");
        order.setCheckoutFingerprint("fixture-checkout");
        CommerceOrderItem item = new CommerceOrderItem();
        item.setProductId(product.getId());
        item.setProductType(ProductType.COURSE);
        item.setProductName(product.getName());
        item.setUnitAmountMinor(1234);
        item.setQuantity(1);
        item.setLineTotalMinor(1234);
        order.addItem(item);
        orderRepository.saveAndFlush(order);

        CommercePaymentAttempt attempt = new CommercePaymentAttempt();
        attempt.setOrder(order);
        attempt.setProvider(PaymentProvider.FAKE);
        attempt.setProviderSessionId("verified-event-session");
        attempt.setStatus(PaymentAttemptStatus.PENDING);
        attempt.setAmountMinor(1234);
        attempt.setCurrency("EUR");
        paymentAttemptRepository.saveAndFlush(attempt);

        for (NormalizedPaymentEvent mismatch : List.of(
                new NormalizedPaymentEvent(PaymentProvider.FAKE, "wrong-amount", order.getId(),
                        PaymentEventType.PAID, "event-payment", 1235, "EUR"),
                new NormalizedPaymentEvent(PaymentProvider.FAKE, "wrong-currency", order.getId(),
                        PaymentEventType.PAID, "event-payment", 1234, "USD"),
                new NormalizedPaymentEvent(PaymentProvider.STRIPE, "wrong-provider", order.getId(),
                        PaymentEventType.PAID, "event-payment", 1234, "EUR"))) {
            CommerceException error = assertThrows(CommerceException.class, () -> paymentEventService.process(mismatch));
            assertEquals(HttpStatus.CONFLICT, error.getStatus());
            assertEquals(0, paymentEventRepository.count());
            assertEquals(0, entitlementRepository.count());
            assertEquals(PaymentAttemptStatus.PENDING,
                    paymentAttemptRepository.findByOrderId(order.getId()).orElseThrow().getStatus());
            mockMvc.perform(get("/api/commerce/orders/{orderId}", order.getId()).cookie(authCookie(buyer)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("PENDING"))
                    .andExpect(jsonPath("$.totalMinor").value(1234))
                    .andExpect(jsonPath("$.currency").value("EUR"))
                    .andExpect(jsonPath("$.items[0].id").value(item.getId().toString()));
            mockMvc.perform(get("/api/entitlements/products/{productId}/access", product.getId()).cookie(authCookie(buyer)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.hasAccess").value(false));
        }

        NormalizedPaymentEvent accepted = new NormalizedPaymentEvent(PaymentProvider.FAKE, "verified-payment",
                order.getId(), PaymentEventType.PAID, "event-payment", 1234, "EUR");
        paymentEventService.process(accepted);
        paymentEventService.process(accepted);
        assertEquals(1, paymentEventRepository.count());
        List<ProductEntitlement> grants = entitlementRepository.findAll();
        assertEquals(1, grants.size());
        assertEquals(item.getId(), grants.get(0).getPurchaseOrderItemId());
        assertEquals(EntitlementStatus.ACTIVE, grants.get(0).getStatus());
        mockMvc.perform(get("/api/commerce/orders/{orderId}", order.getId()).cookie(authCookie(buyer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"))
                .andExpect(jsonPath("$.totalMinor").value(1234));
        mockMvc.perform(get("/api/entitlements/products/{productId}/access", product.getId()).cookie(authCookie(buyer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasAccess").value(true));
    }

    private UUID checkoutOrderId(CourseProduct product, String idempotencyKey) throws Exception {
        String response = createCheckout(List.of(product.getId()), idempotencyKey)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        JsonNode json = objectMapper.readTree(response);
        return UUID.fromString(json.get("orderId").asText());
    }

    private org.springframework.test.web.servlet.ResultActions createCheckout(
            List<UUID> productIds,
            String idempotencyKey
    ) throws Exception {
        return mockMvc.perform(post("/api/commerce/checkout-sessions")
                .cookie(authCookie(buyer), csrfCookie())
                .header("X-XSRF-TOKEN", CSRF)
                .header("Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(java.util.Map.of("productIds", productIds))));
    }

    private org.springframework.test.web.servlet.ResultActions simulate(UUID orderId, String outcome)
            throws Exception {
        return mockMvc.perform(post("/api/dev/commerce/orders/{orderId}/simulate", orderId)
                .cookie(authCookie(admin), csrfCookie())
                .header("X-XSRF-TOKEN", CSRF)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"outcome\":\"" + outcome + "\"}"));
    }

    private CourseProduct createCourse(
            User owner,
            String name,
            String price,
            ProductStatus status
    ) {
        CourseProduct product = new CourseProduct();
        product.setName(name);
        product.setDescription("Description");
        product.setStatus(status);
        product.setType(ProductType.COURSE);
        product.setPrice(new BigDecimal(price));
        product.setUser(owner);
        return productRepository.save(product);
    }

    private User persistUser(String email, Role role) {
        User user = new User();
        user.setUserId(UUID.randomUUID());
        user.setEmail(email);
        user.setPassword("password");
        user.setFirstName("First");
        user.setLastName("Last");
        user.setEnabled(true);
        user.setRoles(Set.of(role));
        return userRepository.save(user);
    }

    private Cookie authCookie(User user) {
        return new Cookie("JWT_TOKEN", jwtProvider.generateToken(user));
    }

    private Cookie csrfCookie() {
        return new Cookie("XSRF-TOKEN", CSRF);
    }
}
