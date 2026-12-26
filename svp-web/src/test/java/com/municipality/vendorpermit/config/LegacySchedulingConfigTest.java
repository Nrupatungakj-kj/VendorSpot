package com.municipality.vendorpermit.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;

import static org.assertj.core.api.Assertions.assertThat;

class LegacySchedulingConfigTest {

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner().withUserConfiguration(LegacySchedulingConfig.class);

    @Test
    void schedulingEnabledInDevAndProdProfiles() {
        runner.withPropertyValues("spring.profiles.active=dev").run(ctx -> {
            assertThat(ctx).hasSingleBean(LegacySchedulingConfig.class);
            assertThat(ctx).hasSingleBean(ScheduledAnnotationBeanPostProcessor.class);
        });
        runner.withPropertyValues("spring.profiles.active=prod").run(ctx -> {
            assertThat(ctx).hasSingleBean(LegacySchedulingConfig.class);
            assertThat(ctx).hasSingleBean(ScheduledAnnotationBeanPostProcessor.class);
        });
    }

    @Test
    void schedulingDisabledInMysqlAndMysqlTestProfiles() {
        runner.withPropertyValues("spring.profiles.active=mysql").run(ctx -> {
            assertThat(ctx).doesNotHaveBean(LegacySchedulingConfig.class);
            assertThat(ctx).doesNotHaveBean(ScheduledAnnotationBeanPostProcessor.class);
        });
        runner.withPropertyValues("spring.profiles.active=mysql-test").run(ctx -> {
            assertThat(ctx).doesNotHaveBean(LegacySchedulingConfig.class);
            assertThat(ctx).doesNotHaveBean(ScheduledAnnotationBeanPostProcessor.class);
        });
    }
}
