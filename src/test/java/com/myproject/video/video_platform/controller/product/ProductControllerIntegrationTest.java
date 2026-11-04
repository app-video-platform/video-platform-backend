package com.myproject.video.video_platform.controller.product;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.myproject.video.video_platform.dto.products.course.CourseLessonCreateRequestDto;
import com.myproject.video.video_platform.dto.products.course.CourseProductRequestDto;
import com.myproject.video.video_platform.dto.products.course.CourseSectionCreateRequestDto;
import com.myproject.video.video_platform.dto.products.course.CourseSectionUpdateRequestDto;
import com.myproject.video.video_platform.dto.products.download.DownloadProductDetailsRequestDto;
import com.myproject.video.video_platform.dto.products.download.DownloadProductRequestDto;
import com.myproject.video.video_platform.dto.products.download.SectionDownloadProductRequestDto;
import com.myproject.video.video_platform.dto.products.consultation.ConsultationProductDetailsDto;
import com.myproject.video.video_platform.dto.products.consultation.ConsultationProductRequestDto;
import com.myproject.video.video_platform.entity.products.consultation.ConnectedCalendar;
import com.myproject.video.video_platform.entity.user.User;
import com.myproject.video.video_platform.repository.auth.UserRepository;
import com.myproject.video.video_platform.repository.products.consultation.ConnectedCalendarRepository;
import com.myproject.video.video_platform.repository.products.consultation.ConsultationProductRepository;
import com.myproject.video.video_platform.repository.products.course.CourseLessonRepository;
import com.myproject.video.video_platform.repository.products.course.CourseProductRepository;
import com.myproject.video.video_platform.repository.products.course.CourseSectionRepository;
import com.myproject.video.video_platform.repository.products.download.DownloadProductRepository;
import com.myproject.video.video_platform.repository.products.download.FileDownloadProductRepository;
import com.myproject.video.video_platform.repository.products.download.SectionDownloadProductRepository;
import com.myproject.video.video_platform.service.digitalocean.SpacesS3Service;
import com.myproject.video.video_platform.service.user.CurrentUserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDateTime;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc(addFilters = false)
@ActiveProfiles("test")
@WithMockUser(roles = "CREATOR")
class ProductControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;
    @Autowired
    private CourseProductRepository courseProductRepository;
    @Autowired
    private CourseSectionRepository courseSectionRepository;
    @Autowired
    private CourseLessonRepository courseLessonRepository;
    @Autowired
    private DownloadProductRepository downloadProductRepository;
    @Autowired
    private SectionDownloadProductRepository sectionDownloadProductRepository;
    @Autowired
    private FileDownloadProductRepository fileDownloadProductRepository;
    @Autowired
    private ConsultationProductRepository consultationProductRepository;
    @Autowired
    private ConnectedCalendarRepository connectedCalendarRepository;

    @Autowired
    private com.myproject.video.video_platform.repository.products.download.DownloadUploadReceiptRepository uploadReceipts;

    @MockBean
    private CurrentUserService currentUserService;
    @MockBean
    private SpacesS3Service spacesS3Service;

    private final AtomicReference<UUID> currentUser = new AtomicReference<>();

    @BeforeEach
    void setUp() {
        Mockito.when(currentUserService.getCurrentUserId()).thenAnswer(invocation -> {
            UUID userId = currentUser.get();
            if (userId == null) {
                throw new IllegalStateException("Current user not configured");
            }
            return userId;
        });
        Mockito.when(spacesS3Service.generatePresignedUrlForPut(Mockito.anyString(), Mockito.any()))
                .thenReturn("https://signed.example.com/upload");

        fileDownloadProductRepository.deleteAll();
        sectionDownloadProductRepository.deleteAll();
        downloadProductRepository.deleteAll();

        courseLessonRepository.deleteAll();
        courseSectionRepository.deleteAll();
        courseProductRepository.deleteAll();

        consultationProductRepository.deleteAll();
        connectedCalendarRepository.deleteAll();

        userRepository.deleteAll();
    }

    @Test
    void createCourseProduct_returnsDraftSectionInDetails() throws Exception {
        User owner = persistUser("owner@example.com");
        currentUser.set(owner.getUserId());

        CourseProductRequestDto dto = new CourseProductRequestDto();
        dto.setType("COURSE");
        dto.setName("Course");
        dto.setDescription("Desc");
        dto.setStatus(null);
        dto.setPrice("free");
        dto.setUserId(owner.getUserId().toString());

        mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dto)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("COURSE"))
                .andExpect(jsonPath("$.pricingModel").value("ONE_TIME"))
                .andExpect(jsonPath("$.billingInterval").doesNotExist())
                .andExpect(jsonPath("$.currency").value("EUR"))
                .andExpect(jsonPath("$.details.sections", hasSize(1)))
                .andExpect(jsonPath("$.details.sections[0].title").value("Draft"));
    }

    @Test
    void getProduct_courseIncludesLessonDescriptionInDetails() throws Exception {
        User owner = persistUser("owner@example.com");
        currentUser.set(owner.getUserId());

        UUID courseId = createCourseProduct(owner);
        UUID draftSectionId = getDraftSectionId(courseId);

        CourseLessonCreateRequestDto create = new CourseLessonCreateRequestDto();
        create.setTitle("Article lesson");
        create.setType("ARTICLE");
        create.setSectionId(draftSectionId.toString());
        create.setUserId(owner.getUserId().toString());
        create.setContent("<p>Hello</p>");
        create.setDescription("Returned from getProduct");

        mockMvc.perform(post("/api/products/course/section/lesson")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(create)))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/products/getProduct")
                        .param("productId", courseId.toString())
                        .param("type", "COURSE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.details.sections[0].lessons", hasSize(1)))
                .andExpect(jsonPath("$.details.sections[0].lessons[0].title").value("Article lesson"))
                .andExpect(jsonPath("$.details.sections[0].lessons[0].description").value("Returned from getProduct"))
                .andExpect(jsonPath("$.details.sections[0].lessons[0].content").value("<p>Hello</p>"));
    }

    @Test
    void getProductById_withoutType_returnsTypedDetails() throws Exception {
        User owner = persistUser("owner@example.com");
        currentUser.set(owner.getUserId());

        UUID downloadId = createDownloadProduct(owner, "Files");

        mockMvc.perform(get("/api/products/{productId}", downloadId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(downloadId.toString()))
                .andExpect(jsonPath("$.type").value("DOWNLOAD"))
                .andExpect(jsonPath("$.details.sections", hasSize(1)))
                .andExpect(jsonPath("$.details.sections[0].title").value("Files"));
    }

    @Test
    void createDownloadProduct_withSections_persistsAndReturnsDetails() throws Exception {
        User owner = persistUser("owner@example.com");
        currentUser.set(owner.getUserId());

        SectionDownloadProductRequestDto section = new SectionDownloadProductRequestDto();
        section.setTitle("Files");
        section.setDescription("Desc");
        section.setPosition(1);
        DownloadProductDetailsRequestDto details = new DownloadProductDetailsRequestDto();
        details.setSections(List.of(section));

        DownloadProductRequestDto dto = new DownloadProductRequestDto();
        dto.setType("DOWNLOAD");
        dto.setName("Download");
        dto.setDescription("Desc");
        dto.setStatus("DRAFT");
        dto.setPrice("0");
        dto.setUserId(owner.getUserId().toString());
        dto.setDetails(details);

        mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dto)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("DOWNLOAD"))
                .andExpect(jsonPath("$.details.sections", hasSize(1)))
                .andExpect(jsonPath("$.details.sections[0].title").value("Files"));
    }

    @Test
    void getProductsSummary_withOwnerId_returnsSummaryCards() throws Exception {
        User owner = persistUser("owner@example.com");
        currentUser.set(owner.getUserId());

        createCourseProduct(owner);
        createDownloadProduct(owner, "Files");

        mockMvc.perform(get("/api/products")
                        .param("ownerId", owner.getUserId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[*].title", containsInAnyOrder("Course", "Download")))
                .andExpect(jsonPath("$[*].status", containsInAnyOrder("DRAFT", "DRAFT")));
    }

    @Test
    void getAllProductsMin_withoutUserId_returnsAllProducts() throws Exception {
        User owner = persistUser("owner@example.com");
        User other = persistUser("other@example.com");

        currentUser.set(owner.getUserId());
        createCourseProduct(owner);

        currentUser.set(other.getUserId());
        createDownloadProduct(other, "Files");

        mockMvc.perform(get("/api/products/get-all-products-min"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[*].title", containsInAnyOrder("Course", "Download")));
    }

    @Test
    void getAllProductsMin_withUserId_returnsOnlyThatUsersProducts() throws Exception {
        User owner = persistUser("owner@example.com");
        User other = persistUser("other@example.com");

        currentUser.set(owner.getUserId());
        createCourseProduct(owner);

        currentUser.set(other.getUserId());
        createDownloadProduct(other, "Files");

        mockMvc.perform(get("/api/products/get-all-products-min")
                        .param("userId", owner.getUserId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].title", is("Course")));
    }

    @Test
    void exploreSearch_findsByProductName() throws Exception {
        User owner = persistUser("owner@example.com");
        User other = persistUser("other@example.com");

        currentUser.set(owner.getUserId());
        CourseProductRequestDto course = new CourseProductRequestDto();
        course.setType("COURSE");
        course.setName("Photography Masterclass");
        course.setDescription("Desc");
        course.setStatus("DRAFT");
        course.setPrice("free");
        course.setUserId(owner.getUserId().toString());
        mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(course)))
                .andExpect(status().isCreated());

        currentUser.set(other.getUserId());
        CourseProductRequestDto otherCourse = new CourseProductRequestDto();
        otherCourse.setType("COURSE");
        otherCourse.setName("Cooking 101");
        otherCourse.setDescription("Desc");
        otherCourse.setStatus("DRAFT");
        otherCourse.setPrice("free");
        otherCourse.setUserId(other.getUserId().toString());
        mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(otherCourse)))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/products/search")
                        .param("term", "photo")
                        .param("page", "0")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].title").value("Photography Masterclass"));
    }

    @Test
    void librarySearch_findsOnlyProductsOwnedByUser() throws Exception {
        User owner = persistUser("owner@example.com");
        User other = persistUser("other@example.com");

        currentUser.set(owner.getUserId());
        CourseProductRequestDto course = new CourseProductRequestDto();
        course.setType("COURSE");
        course.setName("Photography Masterclass");
        course.setDescription("Desc");
        course.setStatus("DRAFT");
        course.setPrice("free");
        course.setUserId(owner.getUserId().toString());
        mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(course)))
                .andExpect(status().isCreated());

        currentUser.set(other.getUserId());
        CourseProductRequestDto otherCourse = new CourseProductRequestDto();
        otherCourse.setType("COURSE");
        otherCourse.setName("Photography for Beginners");
        otherCourse.setDescription("Desc");
        otherCourse.setStatus("DRAFT");
        otherCourse.setPrice("free");
        otherCourse.setUserId(other.getUserId().toString());
        mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(otherCourse)))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/products/search/{userId}/products", owner.getUserId().toString())
                        .param("term", "photo")
                        .param("page", "0")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].createdById").value(owner.getUserId().toString()))
                .andExpect(jsonPath("$.content[0].title").value("Photography Masterclass"));
    }

    @Test
    void updateDownloadProduct_withoutDetails_doesNotWipeSections() throws Exception {
        User owner = persistUser("owner@example.com");
        currentUser.set(owner.getUserId());

        UUID downloadId = createDownloadProduct(owner, "Files");

        JsonNode before = getProduct(downloadId, "DOWNLOAD");
        String sectionId = before.at("/details/sections/0/id").asText();

        DownloadProductRequestDto update = new DownloadProductRequestDto();
        update.setId(downloadId.toString());
        update.setType("DOWNLOAD");
        update.setName("Download updated");
        update.setUserId(owner.getUserId().toString());
        update.setDetails(null);

        mockMvc.perform(put("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(update)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.details.sections", hasSize(1)))
                .andExpect(jsonPath("$.details.sections[0].id").value(sectionId));
    }

    @Test
    void patchProductById_updatesMetadataWithoutWipingDownloadSections() throws Exception {
        User owner = persistUser("owner@example.com");
        currentUser.set(owner.getUserId());

        UUID downloadId = createDownloadProduct(owner, "Files");

        ObjectNode patchBody = objectMapper.createObjectNode();
        patchBody.put("name", "Download renamed");
        patchBody.put("description", "Updated description");

        mockMvc.perform(patch("/api/products/{productId}", downloadId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(patchBody)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Download renamed"))
                .andExpect(jsonPath("$.details.sections", hasSize(1)))
                .andExpect(jsonPath("$.details.sections[0].title").value("Files"));
    }

    @Test
    void patchProductById_updatesCourseMetadataWithoutWipingSectionsAndLessons() throws Exception {
        User owner = persistUser("owner@example.com");
        currentUser.set(owner.getUserId());

        UUID courseId = createCourseProduct(owner);
        UUID sectionId = getDraftSectionId(courseId);
        createCourseLesson(owner, sectionId, "Intro", "VIDEO");

        ObjectNode patchBody = objectMapper.createObjectNode();
        patchBody.put("name", "Course renamed");
        patchBody.put("description", "Updated description");

        mockMvc.perform(patch("/api/products/{productId}", courseId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(patchBody)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Course renamed"))
                .andExpect(jsonPath("$.details.sections", hasSize(1)))
                .andExpect(jsonPath("$.details.sections[0].title").value("Draft"))
                .andExpect(jsonPath("$.details.sections[0].lessons", hasSize(1)))
                .andExpect(jsonPath("$.details.sections[0].lessons[0].title").value("Intro"));
    }

    @Test
    void updateDownloadProduct_withEmptySections_clearsSections() throws Exception {
        User owner = persistUser("owner@example.com");
        currentUser.set(owner.getUserId());

        UUID downloadId = createDownloadProduct(owner, "Files");

        DownloadProductDetailsRequestDto details = new DownloadProductDetailsRequestDto();
        details.setSections(List.of());
        DownloadProductRequestDto update = new DownloadProductRequestDto();
        update.setId(downloadId.toString());
        update.setType("DOWNLOAD");
        update.setUserId(owner.getUserId().toString());
        update.setDetails(details);

        mockMvc.perform(put("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(update)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.details.sections", hasSize(0)));

        JsonNode after = getProduct(downloadId, "DOWNLOAD");
        assertEquals(0, after.at("/details/sections").size());
    }

    @Test
    void deleteProduct_removesEntity() throws Exception {
        User owner = persistUser("owner@example.com");
        currentUser.set(owner.getUserId());

        UUID courseId = createCourseProduct(owner);

        mockMvc.perform(delete("/api/products")
                        .param("userId", owner.getUserId().toString())
                        .param("productType", "COURSE")
                        .param("id", courseId.toString()))
                .andExpect(status().isAccepted());

        mockMvc.perform(get("/api/products/getProduct")
                        .param("productId", courseId.toString())
                        .param("type", "COURSE"))
                .andExpect(status().isNotFound());
    }

    @Test
    void deleteProductById_removesConsultationEntity() throws Exception {
        User owner = persistUser("owner@example.com");
        currentUser.set(owner.getUserId());

        UUID consultationId = createConsultationProduct(owner);

        mockMvc.perform(delete("/api/products/{productId}", consultationId))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/products/{productId}", consultationId))
                .andExpect(status().isNotFound());
    }

    @Test
    void getProduct_invalidTypeParam_returnsBadRequest() throws Exception {
        User owner = persistUser("owner@example.com");
        currentUser.set(owner.getUserId());
        UUID courseId = createCourseProduct(owner);

        mockMvc.perform(get("/api/products/getProduct")
                        .param("productId", courseId.toString())
                        .param("type", "NOT_A_TYPE"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void createProduct_userNotFound_returnsNotFound() throws Exception {
        UUID missingUserId = UUID.randomUUID();
        currentUser.set(missingUserId);

        CourseProductRequestDto dto = new CourseProductRequestDto();
        dto.setType("COURSE");
        dto.setName("Course");
        dto.setDescription("Desc");
        dto.setStatus("DRAFT");
        dto.setPrice("free");
        dto.setUserId(missingUserId.toString());

        mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dto)))
                .andExpect(status().isNotFound());
    }

    @Test
    void updateConsultationProduct_withoutDetails_doesNotWipeExistingDetails() throws Exception {
        User owner = persistUser("owner@example.com");
        currentUser.set(owner.getUserId());

        ConsultationProductDetailsDto details = new ConsultationProductDetailsDto();
        details.setDurationMinutes(60);
        details.setMeetingMethod(ConsultationProductDetailsDto.MeetingMethod.ZOOM);
        details.setBufferBeforeMinutes(5);
        details.setBufferAfterMinutes(10);
        details.setCancellationPolicy("No refunds");

        ConsultationProductRequestDto create = new ConsultationProductRequestDto();
        create.setType("CONSULTATION");
        create.setName("Consult");
        create.setDescription("Desc");
        create.setStatus("DRAFT");
        create.setPrice("free");
        create.setUserId(owner.getUserId().toString());
        create.setDetails(details);

        MvcResult created = mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(create)))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode createdJson = objectMapper.readTree(created.getResponse().getContentAsString());
        UUID id = UUID.fromString(createdJson.get("id").asText());

        ConsultationProductRequestDto update = new ConsultationProductRequestDto();
        update.setId(id.toString());
        update.setType("CONSULTATION");
        update.setName("Consult updated");
        update.setUserId(owner.getUserId().toString());
        update.setDetails(null);

        mockMvc.perform(put("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(update)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.name").value("Consult updated"))
                .andExpect(jsonPath("$.details.durationMinutes").value(60))
                .andExpect(jsonPath("$.details.meetingMethod").value("ZOOM"));
    }

    @Test
    void updateConsultationProduct_withConsultationDetailsAlias_persistsDetails() throws Exception {
        User owner = persistUser("owner@example.com");
        currentUser.set(owner.getUserId());
        UUID consultationId = createConsultationProduct(owner);

        ObjectNode update = objectMapper.createObjectNode();
        update.put("id", consultationId.toString());
        update.put("type", "CONSULTATION");
        update.put("name", "Call?");
        update.put("description", "");
        update.put("price", "free");
        update.put("status", "DRAFT");
        update.put("userId", owner.getUserId().toString());

        ObjectNode consultationDetails = objectMapper.createObjectNode();
        consultationDetails.put("bufferAfterMinutes", 69);
        consultationDetails.put("bufferBeforeMinutes", 69);
        consultationDetails.put("cancellationPolicy", "full_24h");
        consultationDetails.put("confirmationMessage", "Helllo!!");
        consultationDetails.put("customLocation", "");
        consultationDetails.put("durationMinutes", 65);
        consultationDetails.put("maxSessionsPerDay", 69);
        consultationDetails.put("meetingMethod", "GOOGLE");
        update.set("consultationDetails", consultationDetails);

        mockMvc.perform(put("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(update)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.details.durationMinutes").value(65))
                .andExpect(jsonPath("$.details.meetingMethod").value("GOOGLE_MEET"))
                .andExpect(jsonPath("$.details.bufferBeforeMinutes").value(69))
                .andExpect(jsonPath("$.details.bufferAfterMinutes").value(69))
                .andExpect(jsonPath("$.details.maxSessionsPerDay").value(69))
                .andExpect(jsonPath("$.details.confirmationMessage").value("Helllo!!"))
                .andExpect(jsonPath("$.details.cancellationPolicy").value("full_24h"));

        mockMvc.perform(get("/api/products/getProduct")
                        .param("productId", consultationId.toString())
                        .param("type", "CONSULTATION"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.details.meetingMethod").value("GOOGLE_MEET"))
                .andExpect(jsonPath("$.details.durationMinutes").value(65))
                .andExpect(jsonPath("$.details.bufferBeforeMinutes").value(69))
                .andExpect(jsonPath("$.details.bufferAfterMinutes").value(69));
    }

    @Test
    void consultationAvailability_persistsReloadsPreservesAndExplicitlyClears() throws Exception {
        User owner = persistUser("availability-owner@example.com");
        currentUser.set(owner.getUserId());

        ConsultationProductDetailsDto.AvailabilityWindowDto window = new ConsultationProductDetailsDto.AvailabilityWindowDto();
        window.setStartTime("09:00");
        window.setEndTime("17:00");
        ConsultationProductDetailsDto.AvailabilityDayDto monday = new ConsultationProductDetailsDto.AvailabilityDayDto();
        monday.setDay(ConsultationProductDetailsDto.Weekday.MONDAY);
        monday.setEnabled(true);
        monday.setWindows(List.of(window));
        ConsultationProductDetailsDto details = new ConsultationProductDetailsDto();
        details.setWeeklyAvailability(List.of(monday));

        ConsultationProductRequestDto create = new ConsultationProductRequestDto();
        create.setType("CONSULTATION");
        create.setName("Office hours");
        create.setStatus("DRAFT");
        create.setPrice("25");
        create.setUserId(owner.getUserId().toString());
        create.setDetails(details);

        MvcResult result = mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(create)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.details.weeklyAvailability", hasSize(7)))
                .andExpect(jsonPath("$.details.weeklyAvailability[0].day").value("MONDAY"))
                .andExpect(jsonPath("$.details.weeklyAvailability[0].windows[0].startTime").value("09:00"))
                .andReturn();
        UUID id = UUID.fromString(objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asText());

        consultationProductRepository.flush();
        mockMvc.perform(get("/api/products/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.details.weeklyAvailability[0].enabled").value(true));

        mockMvc.perform(patch("/api/products/{id}", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"preserved\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.details.weeklyAvailability[0].windows", hasSize(1)));

        // Repeated edits of an existing weekday must not insert duplicate day rows.
        for (String end : List.of("12:00", "13:00")) {
            String update = "{\"consultationDetails\":{\"weeklyAvailability\":[{\"day\":\"MONDAY\",\"enabled\":true,\"windows\":[{\"startTime\":\"09:00\",\"endTime\":\"" + end + "\"}]}]}}";
            mockMvc.perform(patch("/api/products/{id}", id)
                            .contentType(MediaType.APPLICATION_JSON).content(update))
                    .andExpect(status().isOk());
            consultationProductRepository.flush();
            mockMvc.perform(get("/api/products/{id}", id))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.details.weeklyAvailability[0].windows", hasSize(1)))
                    .andExpect(jsonPath("$.details.weeklyAvailability[0].windows[0].endTime").value(end));
        }

        mockMvc.perform(patch("/api/products/{id}", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"consultationDetails\":{\"weeklyAvailability\":[]}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.details.weeklyAvailability", hasSize(7)))
                .andExpect(jsonPath("$.details.weeklyAvailability[0].enabled").value(false))
                .andExpect(jsonPath("$.details.weeklyAvailability[0].windows", hasSize(0)));
    }

    @Test
    void getAllProductsForUser_returnsFullDetails_includingNewSectionsAndLessons() throws Exception {
        User owner = persistUser("owner@example.com");
        currentUser.set(owner.getUserId());

        UUID courseId = createCourseProduct(owner);
        UUID sectionId = createCourseSection(owner, courseId, "Module 1", 2);
        createCourseLesson(owner, sectionId, "Intro", "VIDEO");

        MvcResult result = mockMvc.perform(get("/api/products")
                        .param("userId", owner.getUserId().toString()))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode root = objectMapper.readTree(result.getResponse().getContentAsString());
        assertEquals(1, root.size());
        JsonNode product = root.get(0);
        assertEquals("COURSE", product.get("type").asText());
        JsonNode sections = product.at("/details/sections");
        assertTrue(sections.isArray());
        JsonNode module1 = null;
        for (JsonNode section : sections) {
            if ("Module 1".equals(section.get("title").asText())) {
                module1 = section;
                break;
            }
        }
        assertNotNull(module1, "Expected Module 1 section in course details");
        assertEquals("Intro", module1.at("/lessons/0/title").asText());
        assertTrue(product.hasNonNull("createdAt"));
        assertTrue(product.hasNonNull("updatedAt"));
    }

    @Test
    void getAllProductsForUser_courseUpdatedAt_changesWhenSectionChanges() throws Exception {
        User owner = persistUser("owner@example.com");
        currentUser.set(owner.getUserId());

        UUID courseId = createCourseProduct(owner);

        JsonNode firstFetch = getProductsForUser(owner).get(0);
        LocalDateTime firstUpdatedAt = LocalDateTime.parse(firstFetch.get("updatedAt").asText());

        CourseSectionCreateRequestDto createSectionDto = new CourseSectionCreateRequestDto();
        createSectionDto.setTitle("Module");
        createSectionDto.setDescription("Desc");
        createSectionDto.setPosition(2);
        createSectionDto.setProductId(courseId.toString());
        createSectionDto.setUserId(owner.getUserId().toString());

        MvcResult createSectionResult = mockMvc.perform(post("/api/products/course/section")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createSectionDto)))
                .andExpect(status().isCreated())
                .andReturn();

        String sectionId = objectMapper.readTree(createSectionResult.getResponse().getContentAsString())
                .get("id")
                .asText();

        CourseSectionUpdateRequestDto updateSectionDto = new CourseSectionUpdateRequestDto();
        updateSectionDto.setId(sectionId);
        updateSectionDto.setTitle("Module Updated");
        updateSectionDto.setDescription("Updated description");
        updateSectionDto.setPosition(2);
        updateSectionDto.setProductId(courseId.toString());
        updateSectionDto.setUserId(owner.getUserId().toString());

        mockMvc.perform(put("/api/products/course/section")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateSectionDto)))
                .andExpect(status().isOk());

        JsonNode secondFetch = getProductsForUser(owner).get(0);
        LocalDateTime secondUpdatedAt = LocalDateTime.parse(secondFetch.get("updatedAt").asText());

        assertFalse(secondUpdatedAt.isBefore(firstUpdatedAt));
    }

    @Test
    void canonicalSectionCrud_supportsDownloadProducts() throws Exception {
        User owner = persistUser("owner@example.com");
        currentUser.set(owner.getUserId());

        UUID downloadId = createDownloadProduct(owner, "Files");
        UUID existingSectionId = getDownloadSectionId(downloadId);

        ObjectNode createBody = objectMapper.createObjectNode();
        createBody.put("title", "Bonuses");
        createBody.put("description", "More files");
        createBody.put("position", 1);

        MvcResult created = mockMvc.perform(post("/api/products/{productId}/sections", downloadId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createBody)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.productId").value(downloadId.toString()))
                .andExpect(jsonPath("$.title").value("Bonuses"))
                .andReturn();

        UUID createdSectionId = UUID.fromString(
                objectMapper.readTree(created.getResponse().getContentAsString()).get("id").asText()
        );

        ObjectNode updateBody = objectMapper.createObjectNode();
        updateBody.put("title", "Bonuses updated");
        updateBody.put("position", 3);

        mockMvc.perform(patch("/api/products/{productId}/sections/{sectionId}", downloadId, createdSectionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateBody)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Bonuses updated"))
                .andExpect(jsonPath("$.position").value(3));

        mockMvc.perform(delete("/api/products/{productId}/sections/{sectionId}", downloadId, existingSectionId))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/products/{productId}", downloadId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.details.sections", hasSize(1)))
                .andExpect(jsonPath("$.details.sections[0].title").value("Bonuses updated"));
    }

    @Test
    void canonicalSectionEndpoint_onConsultationProduct_returnsConflict() throws Exception {
        User owner = persistUser("owner@example.com");
        currentUser.set(owner.getUserId());

        UUID consultationId = createConsultationProduct(owner);

        ObjectNode createBody = objectMapper.createObjectNode();
        createBody.put("title", "Should fail");

        mockMvc.perform(post("/api/products/{productId}/sections", consultationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createBody)))
                .andExpect(status().isConflict());
    }

    @Test
    void canonicalSectionEndpoint_rejectsSectionFromDifferentDownloadProduct() throws Exception {
        User owner = persistUser("owner@example.com");
        currentUser.set(owner.getUserId());

        UUID firstDownloadId = createDownloadProduct(owner, "Files A");
        UUID secondDownloadId = createDownloadProduct(owner, "Files B");
        UUID firstSectionId = getDownloadSectionId(firstDownloadId);

        ObjectNode updateBody = objectMapper.createObjectNode();
        updateBody.put("title", "Wrong product");

        mockMvc.perform(patch("/api/products/{productId}/sections/{sectionId}", secondDownloadId, firstSectionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateBody)))
                .andExpect(status().isNotFound());
    }

    @Test
    void canonicalCourseLessonCrud_supportsCourseProducts() throws Exception {
        User owner = persistUser("owner@example.com");
        currentUser.set(owner.getUserId());

        UUID courseId = createCourseProduct(owner);
        UUID sectionId = getDraftSectionId(courseId);

        ObjectNode createBody = objectMapper.createObjectNode();
        createBody.put("title", "Canonical lesson");
        createBody.put("type", "VIDEO");
        createBody.put("videoUrl", "https://cdn.example.com/video.mp4");
        createBody.put("description", "Created via canonical endpoint");
        createBody.put("position", 1);

        MvcResult created = mockMvc.perform(post("/api/products/{productId}/sections/{sectionId}/lessons", courseId, sectionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createBody)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.sectionId").value(sectionId.toString()))
                .andExpect(jsonPath("$.title").value("Canonical lesson"))
                .andReturn();

        UUID lessonId = UUID.fromString(
                objectMapper.readTree(created.getResponse().getContentAsString()).get("id").asText()
        );

        ObjectNode updateBody = objectMapper.createObjectNode();
        updateBody.put("title", "Canonical article");
        updateBody.put("type", "ARTICLE");
        updateBody.put("content", "<p>Hello</p>");
        updateBody.put("description", "Updated via canonical endpoint");

        mockMvc.perform(patch("/api/products/{productId}/sections/{sectionId}/lessons/{lessonId}", courseId, sectionId, lessonId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateBody)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("ARTICLE"))
                .andExpect(jsonPath("$.content").value("<p>Hello</p>"));

        mockMvc.perform(delete("/api/products/{productId}/sections/{sectionId}/lessons/{lessonId}", courseId, sectionId, lessonId))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/products/{productId}", courseId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.details.sections[0].lessons", hasSize(0)));
    }

    @Test
    void canonicalLessonEndpoint_rejectsSectionFromDifferentCourse() throws Exception {
        User owner = persistUser("owner@example.com");
        currentUser.set(owner.getUserId());

        UUID firstCourseId = createCourseProduct(owner);
        UUID secondCourseId = createCourseProduct(owner);
        UUID firstSectionId = getDraftSectionId(firstCourseId);

        ObjectNode createBody = objectMapper.createObjectNode();
        createBody.put("title", "Wrong course lesson");
        createBody.put("type", "VIDEO");
        createBody.put("videoUrl", "https://cdn.example.com/video.mp4");

        mockMvc.perform(post("/api/products/{productId}/sections/{sectionId}/lessons", secondCourseId, firstSectionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createBody)))
                .andExpect(status().isNotFound());
    }

    @Test
    void canonicalLessonEndpoint_onDownloadProduct_returnsConflict() throws Exception {
        User owner = persistUser("owner@example.com");
        currentUser.set(owner.getUserId());

        UUID downloadId = createDownloadProduct(owner, "Files");
        UUID sectionId = getDownloadSectionId(downloadId);

        ObjectNode createBody = objectMapper.createObjectNode();
        createBody.put("title", "Should fail");
        createBody.put("type", "VIDEO");

        mockMvc.perform(post("/api/products/{productId}/sections/{sectionId}/lessons", downloadId, sectionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createBody)))
                .andExpect(status().isConflict());
    }

    @Test
    void canonicalDownloadFileEndpoints_rejectSectionFromDifferentProduct() throws Exception {
        User owner = persistUser("owner@example.com");
        currentUser.set(owner.getUserId());

        UUID firstDownloadId = createDownloadProduct(owner, "Files A");
        UUID secondDownloadId = createDownloadProduct(owner, "Files B");
        UUID firstSectionId = getDownloadSectionId(firstDownloadId);

        mockMvc.perform(get("/api/products/{productId}/sections/{sectionId}/files/presigned-url", secondDownloadId, firstSectionId)
                        .param("filename", "notes.pdf"))
                .andExpect(status().isNotFound());
    }

    @Test
    void publishedCourseCannotLoseItsLastLessonOrRequiredSection() throws Exception {
        User owner=persistUser("published-content-owner@example.test"); currentUser.set(owner.getUserId());
        UUID id=createCourseProduct(owner); UUID section=getDraftSectionId(id);
        createCourseLesson(owner,section,"First","ARTICLE");createCourseLesson(owner,section,"Last","ARTICLE");
        var lessons=courseLessonRepository.findAll().stream().filter(l->l.getSection().getId().equals(section)).toList();
        UUID first=lessons.get(0).getId();UUID last=lessons.get(1).getId();
        mockMvc.perform(patch("/api/products/{id}",id).contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"PUBLISHED\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/products/{id}/sections/{section}/lessons/{lesson}",id,section,first)).andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/products/{id}/sections/{section}/lessons/{lesson}",id,section,last))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.errors['details.lessons']").exists());
        mockMvc.perform(delete("/api/products/course/section/lesson").param("userId",owner.getUserId().toString()).param("id",last.toString()))
                .andExpect(status().isUnprocessableEntity());
        mockMvc.perform(delete("/api/products/{id}/sections/{section}",id,section)).andExpect(status().isUnprocessableEntity());
        mockMvc.perform(delete("/api/products/course/section").param("userId",owner.getUserId().toString()).param("id",section.toString()))
                .andExpect(status().isUnprocessableEntity());
        var emptyResult=mockMvc.perform(post("/api/products/{id}/sections",id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Empty section\",\"position\":2}")).andExpect(status().isCreated()).andReturn();
        UUID empty=UUID.fromString(objectMapper.readTree(emptyResult.getResponse().getContentAsString()).get("id").asText());
        mockMvc.perform(delete("/api/products/{id}/sections/{section}",id,section)).andExpect(status().isUnprocessableEntity());
        mockMvc.perform(delete("/api/products/{id}/sections/{section}",id,empty)).andExpect(status().isNoContent());
        mockMvc.perform(get("/api/products/{id}",id)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.details.sections[0].lessons",hasSize(1)));
        mockMvc.perform(patch("/api/products/{id}",id).contentType(MediaType.APPLICATION_JSON).content("{\"description\":\"Still valid\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(patch("/api/products/{id}",id).contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"HIDDEN\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/products/{id}/sections/{section}/lessons/{lesson}",id,section,last)).andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/products/course/section").param("userId",owner.getUserId().toString()).param("id",section.toString()))
                .andExpect(status().isOk());
    }

    @Test
    void publishedDownloadCannotLoseItsLastFileOrFileGroup() throws Exception {
        User owner=persistUser("published-file-owner@example.test"); currentUser.set(owner.getUserId());
        UUID id=createDownloadProduct(owner,"Files");UUID section=getDownloadSectionId(id);
        Mockito.when(spacesS3Service.head(Mockito.anyString())).thenReturn(
                software.amazon.awssdk.services.s3.model.HeadObjectResponse.builder().contentLength(1L).contentType("text/plain").build());
        UUID first=confirmSyntheticDownloadFile(id,section,"first.txt");UUID last=confirmSyntheticDownloadFile(id,section,"last.txt");
        mockMvc.perform(patch("/api/products/{id}",id).contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"PUBLISHED\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/products/{id}/sections/{section}/files/{file}",id,section,first)).andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/products/{id}/sections/{section}/files/{file}",id,section,last))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.errors['details.files']").exists());
        mockMvc.perform(delete("/api/products/{id}/sections/{section}",id,section)).andExpect(status().isUnprocessableEntity());
        var emptyResult=mockMvc.perform(post("/api/products/{id}/sections",id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Empty group\",\"position\":2}")).andExpect(status().isCreated()).andReturn();
        UUID empty=UUID.fromString(objectMapper.readTree(emptyResult.getResponse().getContentAsString()).get("id").asText());
        mockMvc.perform(delete("/api/products/{id}/sections/{section}",id,empty)).andExpect(status().isNoContent());
        mockMvc.perform(get("/api/products/{id}",id)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.details.sections[0].files",hasSize(1)));
        mockMvc.perform(patch("/api/products/{id}",id).contentType(MediaType.APPLICATION_JSON).content("{\"description\":\"Still valid\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(patch("/api/products/{id}",id).contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"HIDDEN\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/products/{id}/sections/{section}/files/{file}",id,section,last)).andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/products/{id}/sections/{section}",id,section)).andExpect(status().isNoContent());
    }

    private UUID confirmSyntheticDownloadFile(UUID id,UUID section,String name) throws Exception {
        var issued=mockMvc.perform(get("/api/products/{id}/sections/{section}/files/presigned-url",id,section).param("filename",name))
                .andExpect(status().isOk()).andReturn();
        JsonNode upload=objectMapper.readTree(issued.getResponse().getContentAsString());
        ObjectNode body=objectMapper.createObjectNode();body.put("key",upload.get("key").asText());body.put("fileName",name);
        body.put("fileSize",1);body.put("fileType","text/plain");
        var confirmed=mockMvc.perform(post("/api/products/{id}/sections/{section}/files/confirm-upload",id,section)
                .contentType(MediaType.APPLICATION_JSON).content(body.toString())).andExpect(status().isCreated()).andReturn();
        return UUID.fromString(objectMapper.readTree(confirmed.getResponse().getContentAsString()).get("fileId").asText());
    }

    @Test
    void nonOwnerDeleteCannotReachStorageCleanupButOwnerDeleteCan() throws Exception {
        User owner = persistUser("media-delete-owner@example.test");
        User other = persistUser("media-delete-other@example.test");
        for (String type : List.of("COURSE","DOWNLOAD","CONSULTATION")) {
            currentUser.set(owner.getUserId());
            UUID id = switch(type) {
                case "COURSE" -> createCourseProduct(owner);
                case "DOWNLOAD" -> createDownloadProduct(owner,"Files");
                default -> createConsultationProduct(owner);
            };
            mockMvc.perform(post("/api/products/{id}/media/gallery",id).contentType("image/png").content(new byte[]{1}))
                    .andExpect(status().isOk());
            Mockito.clearInvocations(spacesS3Service);
            currentUser.set(other.getUserId());
            mockMvc.perform(delete("/api/products/{id}",id)).andExpect(status().isForbidden());
            Mockito.verifyNoInteractions(spacesS3Service);
            currentUser.set(owner.getUserId());
            mockMvc.perform(get("/api/products/{id}",id)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.galleryImages",hasSize(1)));
            mockMvc.perform(delete("/api/products/{id}",id)).andExpect(status().isNoContent());
            Mockito.verify(spacesS3Service).delete(Mockito.anyString());
        }
    }

    @Test
    void downloadConfirmationSupportsUnknownBrowserMimeTypeAndStorageParameters() throws Exception {
        User owner = persistUser("unknown-mime@example.test"); currentUser.set(owner.getUserId());
        UUID id = createDownloadProduct(owner,"Opaque file"); UUID section = getDownloadSectionId(id);
        MvcResult result = mockMvc.perform(get("/api/products/{productId}/sections/{sectionId}/files/presigned-url",id,section)
                .param("filename","opaque.unknown")).andExpect(status().isOk()).andReturn();
        JsonNode issued = objectMapper.readTree(result.getResponse().getContentAsString());
        String key=issued.get("key").asText();
        Mockito.when(spacesS3Service.head(key)).thenReturn(software.amazon.awssdk.services.s3.model.HeadObjectResponse.builder()
                .contentLength(1L).contentType("application/octet-stream; charset=binary").build());
        ObjectNode body=objectMapper.createObjectNode(); body.put("sectionId",section.toString());body.put("key",key);
        body.put("fileName","opaque.unknown");body.put("fileSize",1);body.put("fileType","");
        for(int attempt=0;attempt<2;attempt++) {
            mockMvc.perform(post("/api/files/confirm-upload").contentType(MediaType.APPLICATION_JSON).content(body.toString()))
                    .andExpect(status().isCreated());
        }
        assertEquals(1,fileDownloadProductRepository.count());
        assertEquals("application/octet-stream",fileDownloadProductRepository.findAll().get(0).getFileType());
    }

    @Test
    void confirmationRejectsForeignUnissuedMissingAndMismatchedUploads() throws Exception {
        User owner = persistUser("receipt-owner@example.test");
        currentUser.set(owner.getUserId());
        UUID productId = createDownloadProduct(owner,"Receipt target");
        UUID sectionId = getDownloadSectionId(productId);
        MvcResult issued = mockMvc.perform(get("/api/products/{productId}/sections/{sectionId}/files/presigned-url",productId,sectionId)
                        .param("filename","notes.pdf")).andExpect(status().isOk()).andReturn();
        JsonNode upload = objectMapper.readTree(issued.getResponse().getContentAsString());
        ObjectNode body = objectMapper.createObjectNode();
        body.put("sectionId",sectionId.toString()); body.put("fileName","notes.pdf");
        body.put("fileSize",1234); body.put("fileType","application/pdf");
        String key = upload.get("key").asText();
        // An invented key in the correct namespace still lacks a server-issued receipt.
        body.put("key",key.replace(key.substring(key.lastIndexOf('/')+1,key.lastIndexOf('/')+37),UUID.randomUUID().toString()));
        for (String endpoint : List.of("/api/files/confirm-upload","/api/products/"+productId+"/sections/"+sectionId+"/files/confirm-upload")) {
            mockMvc.perform(post(endpoint).contentType(MediaType.APPLICATION_JSON).content(body.toString())).andExpect(status().isBadRequest());
        }
        User foreign = persistUser("receipt-foreign@example.test");
        currentUser.set(foreign.getUserId());
        UUID foreignId = createDownloadProduct(foreign,"Foreign receipt"); UUID foreignSection = getDownloadSectionId(foreignId);
        MvcResult foreignUpload = mockMvc.perform(get("/api/products/{productId}/sections/{sectionId}/files/presigned-url",foreignId,foreignSection)
                .param("filename","notes.pdf")).andExpect(status().isOk()).andReturn();
        currentUser.set(owner.getUserId());
        body.put("key",objectMapper.readTree(foreignUpload.getResponse().getContentAsString()).get("key").asText());
        for (String endpoint : List.of("/api/files/confirm-upload","/api/products/"+productId+"/sections/"+sectionId+"/files/confirm-upload")) {
            mockMvc.perform(post(endpoint).contentType(MediaType.APPLICATION_JSON).content(body.toString())).andExpect(status().isForbidden());
        }
        body.put("key",key);
        Mockito.when(spacesS3Service.head(key)).thenThrow(software.amazon.awssdk.services.s3.model.NoSuchKeyException.builder().message("synthetic missing object").build());
        mockMvc.perform(post("/api/files/confirm-upload").contentType(MediaType.APPLICATION_JSON).content(body.toString())).andExpect(status().isBadRequest());
        Mockito.doReturn(software.amazon.awssdk.services.s3.model.HeadObjectResponse.builder().contentLength(1233L).contentType("application/pdf").build()).when(spacesS3Service).head(key);
        mockMvc.perform(post("/api/files/confirm-upload").contentType(MediaType.APPLICATION_JSON).content(body.toString())).andExpect(status().isBadRequest());
        Mockito.doReturn(software.amazon.awssdk.services.s3.model.HeadObjectResponse.builder().contentLength(1234L).contentType("text/plain").build()).when(spacesS3Service).head(key);
        mockMvc.perform(post("/api/files/confirm-upload").contentType(MediaType.APPLICATION_JSON).content(body.toString())).andExpect(status().isBadRequest());
        body.put("fileSize",-1);
        mockMvc.perform(post("/api/files/confirm-upload").contentType(MediaType.APPLICATION_JSON).content(body.toString())).andExpect(status().isBadRequest());
        assertEquals(0,fileDownloadProductRepository.count());
        body.put("fileSize",1234); body.put("fileType","invalid mime");
        mockMvc.perform(post("/api/files/confirm-upload").contentType(MediaType.APPLICATION_JSON).content(body.toString())).andExpect(status().isBadRequest());
        body.put("fileType","application/pdf"); body.put("fileUrl","https://untrusted.example/asset");
        mockMvc.perform(post("/api/files/confirm-upload").contentType(MediaType.APPLICATION_JSON).content(body.toString())).andExpect(status().isBadRequest());
        assertEquals(0,fileDownloadProductRepository.count());
        body.remove("fileUrl");
        var receipt = uploadReceipts.findAll().stream().filter(value -> value.getObjectKey().equals(key)).findFirst().orElseThrow();
        receipt.setExpiresAt(java.time.Instant.now().minusSeconds(1));
        uploadReceipts.saveAndFlush(receipt);
        mockMvc.perform(post("/api/files/confirm-upload").contentType(MediaType.APPLICATION_JSON).content(body.toString())).andExpect(status().isBadRequest());
        assertEquals(0,fileDownloadProductRepository.count());
        receipt.setExpiresAt(java.time.Instant.now().plusSeconds(300));
        uploadReceipts.saveAndFlush(receipt);
        Mockito.doReturn(software.amazon.awssdk.services.s3.model.HeadObjectResponse.builder().contentLength(1234L).contentType("application/pdf").build()).when(spacesS3Service).head(key);
        mockMvc.perform(post("/api/files/confirm-upload").contentType(MediaType.APPLICATION_JSON).content(body.toString())).andExpect(status().isCreated());
        assertEquals(1,fileDownloadProductRepository.count(),"Rejected confirms must preserve the unused receipt for a valid retry");
    }

    @Test
    void canonicalDownloadFileEndpoints_supportDownloadProductsAndRejectCourseProducts() throws Exception {
        User owner = persistUser("owner@example.com");
        currentUser.set(owner.getUserId());

        UUID downloadId = createDownloadProduct(owner, "Files");
        UUID downloadSectionId = getDownloadSectionId(downloadId);

        MvcResult presigned = mockMvc.perform(get("/api/products/{productId}/sections/{sectionId}/files/presigned-url", downloadId, downloadSectionId)
                        .param("filename", "notes.pdf"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fileId").exists())
                .andExpect(jsonPath("$.presignedUrl").value("https://signed.example.com/upload")).andReturn();

        ObjectNode confirmBody = objectMapper.createObjectNode();
        confirmBody.put("sectionId", downloadSectionId.toString());
        JsonNode issued = objectMapper.readTree(presigned.getResponse().getContentAsString());
        confirmBody.put("key", issued.get("key").asText());
        confirmBody.put("fileUrl", issued.get("fileUrl").asText());
        Mockito.when(spacesS3Service.head(issued.get("key").asText())).thenReturn(
                software.amazon.awssdk.services.s3.model.HeadObjectResponse.builder().contentLength(1234L).contentType("application/pdf").build());
        confirmBody.put("fileName", "notes.pdf");
        confirmBody.put("fileSize", 1234);
        confirmBody.put("fileType", "application/pdf");

        MvcResult confirmResult = mockMvc.perform(post("/api/products/{productId}/sections/{sectionId}/files/confirm-upload", downloadId, downloadSectionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(confirmBody)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.fileId").exists())
                .andExpect(jsonPath("$.fileName").value("notes.pdf"))
                .andReturn();

        String fileId = objectMapper.readTree(confirmResult.getResponse().getContentAsString()).get("fileId").asText();
        assertEquals(1, fileDownloadProductRepository.count());
        mockMvc.perform(post("/api/files/confirm-upload").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(confirmBody)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.fileId").value(fileId));
        assertEquals(1, fileDownloadProductRepository.count(), "Repeat confirmation must not duplicate metadata");

        mockMvc.perform(delete("/api/products/{productId}/sections/{sectionId}/files/{fileId}", downloadId, downloadSectionId, fileId))
                .andExpect(status().isNoContent());
        assertEquals(0, fileDownloadProductRepository.count());

        UUID courseId = createCourseProduct(owner);
        UUID courseSectionId = getDraftSectionId(courseId);

        mockMvc.perform(get("/api/products/{productId}/sections/{sectionId}/files/presigned-url", courseId, courseSectionId)
                        .param("filename", "video.mp4"))
                .andExpect(status().isConflict());
    }

    @Test
    void missingCalendarExpiryDoesNotBreakOwnerListOrConsultationReads() throws Exception {
        User owner = persistUser("calendar-expiry-owner@example.test");
        User other = persistUser("calendar-expiry-other@example.test");
        currentUser.set(owner.getUserId());
        UUID productId = createConsultationProduct(owner);
        var expiry = ZonedDateTime.parse("2027-01-02T10:00:00Z");
        ConnectedCalendar known = connectedCalendarRepository.saveAndFlush(ConnectedCalendar.builder()
                .teacherId(owner.getUserId()).provider(ConnectedCalendar.Provider.GOOGLE)
                .oauthTokenEnc("synthetic-encrypted-access").refreshTokenEnc("synthetic-encrypted-refresh").expiresAt(expiry).build());
        ConnectedCalendar unknown = connectedCalendarRepository.saveAndFlush(ConnectedCalendar.builder()
                .teacherId(owner.getUserId()).provider(ConnectedCalendar.Provider.MICROSOFT)
                .oauthTokenEnc("synthetic-encrypted-access").refreshTokenEnc("synthetic-encrypted-refresh").expiresAt(null).build());
        connectedCalendarRepository.saveAndFlush(ConnectedCalendar.builder()
                .teacherId(owner.getUserId()).provider(ConnectedCalendar.Provider.ICLOUD)
                .oauthTokenEnc("synthetic-encrypted-access").refreshTokenEnc("synthetic-encrypted-refresh").expiresAt(expiry).build());
        var foreign = connectedCalendarRepository.saveAndFlush(ConnectedCalendar.builder()
                .teacherId(other.getUserId()).provider(ConnectedCalendar.Provider.GOOGLE)
                .oauthTokenEnc("synthetic-encrypted-access").refreshTokenEnc("synthetic-encrypted-refresh").expiresAt(null).build());
        for (String path : List.of("/api/calendars", "/api/products/" + productId,
                "/api/products/getProduct?productId=" + productId + "&type=CONSULTATION")) {
            var result = mockMvc.perform(get(path)).andExpect(status().isOk()).andReturn();
            JsonNode response = objectMapper.readTree(result.getResponse().getContentAsString());
            JsonNode calendars = response.isArray() ? response : response.path("details").path("connectedCalendars");
            assertEquals(3, calendars.size());
            java.util.Map<String, JsonNode> byId = new java.util.HashMap<>();
            calendars.forEach(c -> byId.put(c.path("id").asText(), c));
            assertFalse(byId.containsKey(foreign.getId().toString()));
            JsonNode missing = byId.get(unknown.getId().toString()); assertNotNull(missing);
            assertEquals("MICROSOFT", missing.path("provider").asText());
            assertTrue(missing.path("expiresAt").isNull() || missing.path("expiresAt").isMissingNode());
            assertEquals(expiry.toInstant(), ZonedDateTime.parse(byId.get(known.getId().toString()).path("expiresAt").asText()).toInstant());
            assertFalse(result.getResponse().getContentAsString().contains("synthetic-encrypted-access"));
            assertFalse(result.getResponse().getContentAsString().contains("synthetic-encrypted-refresh"));
        }
        org.junit.jupiter.api.Assertions.assertNull(connectedCalendarRepository.findById(unknown.getId()).orElseThrow().getExpiresAt());
    }

    @Test
    void consultationProductResponse_includesConnectedCalendarsUnderDetails() throws Exception {
        User owner = persistUser("owner@example.com");
        currentUser.set(owner.getUserId());

        UUID consultationId = createConsultationProduct(owner);

        ConnectedCalendar cal = ConnectedCalendar.builder()
                .teacherId(owner.getUserId())
                .provider(ConnectedCalendar.Provider.GOOGLE)
                .oauthTokenEnc("enc")
                .refreshTokenEnc("enc2")
                .expiresAt(ZonedDateTime.now())
                .build();
        connectedCalendarRepository.save(cal);

        mockMvc.perform(get("/api/products/getProduct")
                        .param("productId", consultationId.toString())
                        .param("type", "CONSULTATION"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("CONSULTATION"))
                .andExpect(jsonPath("$.details.connectedCalendars", hasSize(1)))
                .andExpect(jsonPath("$.details.connectedCalendars[0].provider").value("GOOGLE"));
    }

    private User persistUser(String email) {
        User user = new User();
        user.setUserId(UUID.randomUUID());
        user.setEmail(email);
        user.setPassword("password");
        user.setFirstName("First");
        user.setLastName("Last");
        user.setEnabled(true);
        return userRepository.save(user);
    }

    private UUID createCourseProduct(User owner) throws Exception {
        CourseProductRequestDto dto = new CourseProductRequestDto();
        dto.setType("COURSE");
        dto.setName("Course");
        dto.setDescription("Desc");
        dto.setStatus("DRAFT");
        dto.setPrice("free");
        dto.setUserId(owner.getUserId().toString());

        MvcResult result = mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dto)))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        return UUID.fromString(json.get("id").asText());
    }

    private UUID createDownloadProduct(User owner, String sectionTitle) throws Exception {
        SectionDownloadProductRequestDto section = new SectionDownloadProductRequestDto();
        section.setTitle(sectionTitle);
        section.setPosition(1);
        DownloadProductDetailsRequestDto details = new DownloadProductDetailsRequestDto();
        details.setSections(List.of(section));

        DownloadProductRequestDto dto = new DownloadProductRequestDto();
        dto.setType("DOWNLOAD");
        dto.setName("Download");
        dto.setDescription("Desc");
        dto.setStatus("DRAFT");
        dto.setPrice("free");
        dto.setUserId(owner.getUserId().toString());
        dto.setDetails(details);

        MvcResult result = mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dto)))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        return UUID.fromString(json.get("id").asText());
    }

    private UUID createConsultationProduct(User owner) throws Exception {
        ConsultationProductRequestDto dto = new ConsultationProductRequestDto();
        dto.setType("CONSULTATION");
        dto.setName("Consult");
        dto.setDescription("Desc");
        dto.setStatus("DRAFT");
        dto.setPrice("free");
        dto.setUserId(owner.getUserId().toString());
        dto.setDetails(null);

        MvcResult result = mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dto)))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        return UUID.fromString(json.get("id").asText());
    }

    private UUID getDraftSectionId(UUID courseId) {
        return courseSectionRepository.findAll().stream()
                .filter(section -> section.getCourse().getId().equals(courseId))
                .findFirst()
                .map(section -> section.getId())
                .orElseThrow();
    }

    private UUID getDownloadSectionId(UUID downloadId) {
        return sectionDownloadProductRepository.findAll().stream()
                .filter(section -> section.getDownloadProduct().getId().equals(downloadId))
                .findFirst()
                .map(section -> section.getId())
                .orElseThrow();
    }

    private JsonNode getProduct(UUID productId, String type) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/products/getProduct")
                        .param("productId", productId.toString())
                        .param("type", type))
                .andExpect(status().isOk())
                .andReturn();

        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode getProductsForUser(User owner) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/products")
                        .param("userId", owner.getUserId().toString()))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private UUID createCourseSection(User owner, UUID courseId, String title, Integer position) throws Exception {
        CourseSectionCreateRequestDto dto = new CourseSectionCreateRequestDto();
        dto.setTitle(title);
        dto.setProductId(courseId.toString());
        dto.setUserId(owner.getUserId().toString());
        dto.setDescription("");
        dto.setPosition(position);

        MvcResult result = mockMvc.perform(post("/api/products/course/section")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dto)))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        return UUID.fromString(json.get("id").asText());
    }

    private void createCourseLesson(User owner, UUID sectionId, String title, String type) throws Exception {
        CourseLessonCreateRequestDto dto = new CourseLessonCreateRequestDto();
        dto.setTitle(title);
        dto.setType(type);
        dto.setSectionId(sectionId.toString());
        dto.setUserId(owner.getUserId().toString());
        dto.setVideoUrl("https://cdn.example.com/video.mp4");
        dto.setContent("<p>ignored</p>");

        mockMvc.perform(post("/api/products/course/section/lesson")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dto)))
                .andExpect(status().isCreated());
    }
}
