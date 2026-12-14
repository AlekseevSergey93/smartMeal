package org.smart.meal.i18n;

import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

class AppLocaleTest {

    @Test
    void greekIsOnlyASourceLanguage() {
        assertThat(AppLocale.fromCode("el")).isEqualTo(AppLocale.EL);
        assertThat(AppLocale.EL.isUserFacing()).isFalse();
        assertThat(AppLocale.userFacing()).containsExactly(AppLocale.EN, AppLocale.RU);
    }

    @Test
    void greekRequestLocaleFallsBackToTheBaseLocale() {
        assertThat(AppLocale.from(Locale.forLanguageTag("el-CY"))).isEqualTo(AppLocale.BASE);
        assertThat(AppLocale.from(Locale.forLanguageTag("ru"))).isEqualTo(AppLocale.RU);
    }
}
