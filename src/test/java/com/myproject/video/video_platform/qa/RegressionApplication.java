package com.myproject.video.video_platform.qa;

import com.myproject.video.video_platform.VideoPlatformApplication;
import com.myproject.video.video_platform.common.enums.user.UserRole;
import com.myproject.video.video_platform.dto.authetication.GoogleLoginRequest;
import com.myproject.video.video_platform.entity.user.User;
import com.myproject.video.video_platform.repository.auth.RoleRepository;
import com.myproject.video.video_platform.repository.auth.UserRepository;
import com.myproject.video.video_platform.service.security.GoogleTokenVerifier;
import com.myproject.video.video_platform.service.security.JwtProvider;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.sendgrid.Method;
import com.sendgrid.Request;
import com.sendgrid.Response;
import com.sendgrid.SendGrid;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Starts the real application with disposable identities and local provider boundaries. */
public final class RegressionApplication {

    private RegressionApplication() {
    }

    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(VideoPlatformApplication.class, Fixtures.class);
        app.addInitializers(context -> requireDisposableConfiguration(context.getEnvironment()));
        app.run(args);
    }

    private static void requireDisposableConfiguration(Environment env) {
        String jdbcUrl = env.getRequiredProperty("spring.datasource.url");
        if (!jdbcUrl.matches("jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/qa_[a-f0-9]{12}")
                || !"127.0.0.1".equals(env.getProperty("server.address"))
                || !"none".equals(env.getProperty("spring.jpa.hibernate.ddl-auto"))
                || !env.getProperty("spring.liquibase.enabled", Boolean.class, false)
                || !env.getRequiredProperty("app.frontend.url").matches("https://127\\.0\\.0\\.1:[0-9]+")
                || !env.getRequiredProperty("digitalocean.spaces.originEndpointUrl")
                        .matches("http://127\\.0\\.0\\.1:[0-9]+")
                || !env.getRequiredProperty("qa.calendar.token-origin").matches("http://127\\.0\\.0\\.1:[0-9]+")) {
            throw new IllegalStateException("Regression runtime requires an isolated loopback configuration");
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Fixtures {

        @Bean
        static BeanPostProcessor localCalendarTokenTransport(Environment env) {
            return new CalendarProviderTransport(env.getRequiredProperty("qa.calendar.token-origin"));
        }

        @Bean
        static BeanPostProcessor isolatedDocsIdentity(Environment env, ObjectProvider<PasswordEncoder> passwords) {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String name) {
                    String password = env.getProperty("qa.docs-password");
                    if (!name.equals("docsUsers") || password == null) {
                        return bean;
                    }
                    UserDetails user = org.springframework.security.core.userdetails.User.withUsername("regression-docs")
                            .password(passwords.getObject().encode(password)).roles("DOCS").build();
                    return new InMemoryUserDetailsManager(user);
                }
            };
        }

        @Bean
        ApplicationRunner regressionAccounts(UserRepository users, RoleRepository roles,
                                             PasswordEncoder passwords, Environment env) {
            return args -> {
                String hash = passwords.encode(env.getRequiredProperty("qa.account-password"));
                User buyer = create(users, roles, hash, "buyer", UserRole.USER);
                create(users, roles, hash, "buyer-two", UserRole.USER);
                create(users, roles, hash, "creator", UserRole.CREATOR);
                create(users, roles, hash, "creator-two", UserRole.CREATOR);
                create(users, roles, hash, "admin", UserRole.ADMIN);
                String expiredCookieFile = env.getProperty("qa.expired-cookie-file");
                if (expiredCookieFile != null) {
                    JwtProvider expiredIssuer = new JwtProvider();
                    ReflectionTestUtils.setField(expiredIssuer, "jwtSecret", env.getRequiredProperty("jwt.secret"));
                    ReflectionTestUtils.setField(expiredIssuer, "jwtExpirationInMillis", -60_000L);
                    Path file = Files.createFile(Path.of(expiredCookieFile),
                            PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
                    Files.writeString(file, expiredIssuer.generateToken(buyer));
                }
                Files.createFile(Path.of(env.getRequiredProperty("qa.ready-file")));
            };
        }

        private User create(UserRepository users, RoleRepository roles, String hash, String name, UserRole role) {
            User user = new User(name + "@example.test", hash);
            user.setUserId(UUID.randomUUID());
            user.setFirstName("Regression");
            user.setLastName(name);
            user.setEnabled(true);
            user.setOnboardingcompleted(true);
            user.setRoles(Set.of(roles.findByRoleName(role.name())));
            return users.save(user);
        }

        @Bean
        @Primary
        GoogleTokenVerifier localGoogleVerifier() {
            return new GoogleTokenVerifier() {
                @Override
                public GoogleIdToken.Payload verify(GoogleLoginRequest request) {
                    return null;
                }
            };
        }

        @Bean
        @Primary
        SendGrid localMailCapture(ObjectMapper mapper, Environment env) {
            Path directory = Path.of(env.getRequiredProperty("qa.mail-directory"));
            return new SendGrid("synthetic") {
                @Override
                public Response api(Request request) throws IOException {
                    if (request.getMethod() != Method.POST || !"mail/send".equals(request.getEndpoint())) {
                        throw new IOException("Unexpected request to the local mail capture");
                    }
                    var mail = mapper.readTree(request.getBody());
                    String recipient = mail.at("/personalizations/0/to/0/email").asText();
                    if (!recipient.matches("[a-z0-9-]+@example\\.test")) {
                        throw new IOException("Local mail capture accepts synthetic recipients only");
                    }
                    Files.writeString(directory.resolve(recipient + ".json"), request.getBody());
                    return new Response(202, "", Map.of());
                }
            };
        }
    }
}
