package com.cookly.common.util;

import com.cookly.common.exception.BadRequestException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NormalizationUtilsTest {

    @Test
    void shouldStripVietnameseAccentsIncludingDWithStroke() {
        assertThat(NormalizationUtils.stripVietnameseAccents("Đồ Ăn Sáng & Phở Bò"))
                .isEqualTo("Do An Sang & Pho Bo");
        assertThat(NormalizationUtils.stripVietnameseAccents("đậu hũ non"))
                .isEqualTo("dau hu non");
        assertThat(NormalizationUtils.stripVietnameseAccents(null)).isNull();
    }

    @Test
    void shouldNormalizeSearchText_collapsingPunctuationAndWhitespace() {
        assertThat(NormalizationUtils.normalizeSearchText("  Thịt bò   (thăn)  "))
                .isEqualTo("thit bo than");
        assertThat(NormalizationUtils.normalizeSearchText("Đường phèn - loại 1"))
                .isEqualTo("duong phen loai 1");
        assertThat(NormalizationUtils.normalizeSearchText("   --- !!!   ")).isNull();
    }

    @Test
    void shouldGenerateKebabCaseSlugFromVietnameseText() {
        assertThat(NormalizationUtils.generateSlug("Món Nước & Bún Phở"))
                .isEqualTo("mon-nuoc-bun-pho");
        assertThat(NormalizationUtils.generateSlug("Đồ Ăn Chay"))
                .isEqualTo("do-an-chay");
        assertThat(NormalizationUtils.generateSlug("   ***   ")).isNull();
    }

    @Test
    void shouldNormalizeCodeAndUrlsAndEscapeSqlLikeWildcards() {
        assertThat(NormalizationUtils.normalizeCode("  main_dish-1 ")).isEqualTo("MAIN_DISH-1");
        assertThat(NormalizationUtils.normalizeCode("   ")).isNull();

        assertThat(NormalizationUtils.normalizeHttpUrl(" https://res.cloudinary.com/demo/cat.jpg ", "imageUrl"))
                .isEqualTo("https://res.cloudinary.com/demo/cat.jpg");
        assertThatThrownBy(() -> NormalizationUtils.normalizeHttpUrl("javascript:alert(1)", "imageUrl"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> NormalizationUtils.normalizeHttpUrl("https://", "imageUrl"))
                .isInstanceOf(BadRequestException.class);

        assertThat(NormalizationUtils.escapeSqlLike("100%_test\\ok"))
                .isEqualTo("100\\%\\_test\\\\ok");

        assertThat(NormalizationUtils.rejectHtmlMarkup("Thời gian < 30 phút & gọn", "description"))
                .isEqualTo("Thời gian < 30 phút & gọn");
        assertThatThrownBy(() -> NormalizationUtils.rejectHtmlMarkup("<script>alert(1)</script>", "name"))
                .isInstanceOf(BadRequestException.class)
                .extracting(ex -> ((BadRequestException) ex).getErrorCode())
                .isEqualTo("INVALID_TEXT_INPUT");
        assertThatThrownBy(() -> NormalizationUtils.rejectHtmlMarkup("<img src=x onerror=alert(1)>", "description"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> NormalizationUtils.rejectHtmlMarkup("javascript:alert(1)", "name"))
                .isInstanceOf(BadRequestException.class);
    }
}
