package com.myproject.video.video_platform.controller.commerce;

import com.myproject.video.video_platform.service.commerce.CommerceOrderQueryService;
import com.myproject.video.video_platform.service.commerce.CommercePaymentEventService;
import com.myproject.video.video_platform.service.commerce.payment.FakePaymentGateway;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class CommerceSimulationConfigurationTest {

    @ParameterizedTest(name = "{0} with simulation enabled={1}")
    @CsvSource({
            "dev, true, true",
            "dev, false, false",
            "test, true, true",
            "test, false, false",
            "regression, true, false",
            "regression, false, false"
    })
    void simulatorRequiresSupportedProfileAndFlag(String profile, boolean enabled, boolean exposed) {
        new ApplicationContextRunner()
                .withInitializer(context -> context.getEnvironment().setActiveProfiles(profile))
                .withUserConfiguration(FakePaymentGateway.class, DevCommerceController.class)
                .withBean(CommercePaymentEventService.class, () -> mock(CommercePaymentEventService.class))
                .withBean(CommerceOrderQueryService.class, () -> mock(CommerceOrderQueryService.class))
                .withPropertyValues("app.commerce.provider=fake", "app.commerce.fake.enabled=" + enabled)
                .run(context -> {
                    assertThat(context).hasSingleBean(FakePaymentGateway.class);
                    assertThat(context.getBeansOfType(DevCommerceController.class)).hasSize(exposed ? 1 : 0);
                });
    }
}
