package com.apgift.accounts.messaging;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

/** Regression (final integration review): with no providers (production default) each sender type has one bean. */
class MessagingConfigTest {

    @Configuration
    @EnableConfigurationProperties(MessagingProperties.class)
    static class Props {
    }

    @Test
    void noProvidersGiveOneUnavailableBeanPerSenderType() {
        new ApplicationContextRunner().withUserConfiguration(Props.class, MessagingConfig.class)
                .withPropertyValues("app.messaging.sms-provider=none", "app.messaging.email-provider=none")
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    assertThat(ctx).hasSingleBean(SmsSender.class);
                    assertThat(ctx).hasSingleBean(EmailSender.class);
                    assertThat(ctx.getBean(SmsSender.class).available()).isFalse();
                    assertThat(ctx.getBean(EmailSender.class).available()).isFalse();
                });
    }
}
