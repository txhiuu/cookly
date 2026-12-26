import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { Badge } from "@/components/ui/badge";
import { Card, CardHeader } from "@/components/ui/card";
import { Container } from "@/components/ui/container";
import { Heading, Text } from "@/components/ui/typography";
import { DesignSystemShowcaseClient } from "./_components/DesignSystemShowcaseClient";
import { PREVIEW_COLOR_SWATCHES } from "./_fixtures/preview-data";

export const metadata: Metadata = {
  title: "Design System Preview (Dev Only)",
  robots: {
    index: false,
    follow: false,
  },
};

export default function DesignSystemPreviewPage() {
  if (process.env.NODE_ENV === "production") {
    notFound();
  }

  return (
    <section className="py-10 sm:py-14">
      <Container className="space-y-12">
        <header className="max-w-3xl space-y-3 border-b border-border pb-8">
          <Badge variant="butter">DEV ONLY • NOINDEX • STATIC FIXTURES</Badge>
          <Heading variant="display">
            Cookly — Design System v1.0 Preview
          </Heading>
          <Text variant="body-lg" muted>
            Mỗi món ngon – Một câu chuyện. Trang kiểm tra trực quan tokens,
            typography scale và shared UI primitives trước khi dựng các màn hình
            nghiệp vụ.
          </Text>
        </header>

        {/* Color Palette */}
        <section aria-labelledby="ds-colors">
          <Heading variant="section" id="ds-colors">
            01 • Official Color Tokens
          </Heading>
          <Heading variant="h2" className="mt-1 mb-4">
            Warm Modern Editorial Palette
          </Heading>
          <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-5">
            {PREVIEW_COLOR_SWATCHES.map((swatch) => (
              <Card key={swatch.cssVar} variant="surface">
                <CardHeader className="space-y-3 p-4">
                  <div
                    className={`h-16 w-full rounded-[var(--radius-control)] border border-border ${swatch.swatchClass}`}
                    aria-hidden="true"
                  />
                  <div>
                    <p className="text-sm font-semibold text-text-primary">
                      {swatch.name}
                    </p>
                    <p className="text-xs font-mono text-text-muted">
                      {swatch.hex} • {swatch.cssVar}
                    </p>
                    <p className="mt-1 text-xs text-text-secondary">
                      {swatch.role}
                    </p>
                  </div>
                </CardHeader>
              </Card>
            ))}
          </div>
        </section>

        {/* Typography Scale */}
        <section aria-labelledby="ds-typography">
          <Heading variant="section" id="ds-typography">
            02 • Typography Scale (Lora &amp; Plus Jakarta Sans)
          </Heading>
          <Heading variant="h2" className="mt-1 mb-4">
            Editorial Headings, UI Body &amp; Tabular Numerals
          </Heading>
          <Card variant="surface">
            <CardHeader className="space-y-4">
              <div className="border-b border-border pb-3">
                <Text variant="caption">Display / Hero (Lora)</Text>
                <Heading variant="display" as="p">
                  Mỗi món ngon – Một câu chuyện
                </Heading>
              </div>
              <div className="border-b border-border pb-3">
                <Text variant="caption">H1 (Lora)</Text>
                <Heading variant="h1" as="p">
                  Bữa cơm gia đình ấm áp từ gian bếp nhỏ
                </Heading>
              </div>
              <div className="border-b border-border pb-3">
                <Text variant="caption">H2 (Lora) &amp; H3 (Sans)</Text>
                <Heading variant="h2" as="p">
                  Bí quyết nước dùng phở trong ngọt tự nhiên
                </Heading>
                <Heading variant="h3" as="p" className="mt-2">
                  Chuẩn bị nguyên liệu tươi theo mùa
                </Heading>
              </div>
              <div className="grid gap-4 sm:grid-cols-2">
                <div className="space-y-2">
                  <Text variant="caption">Body Large / Body / Body Small</Text>
                  <Text variant="body-lg">
                    Body large: Từng nhánh quế, cánh hồi được rang nhẹ trên chảo gang trước khi thả vào nồi hầm.
                  </Text>
                  <Text variant="body">
                    Body: Đun lửa liu riu để giữ độ trong tự nhiên mà không cần dùng gia vị công nghiệp.
                  </Text>
                  <Text variant="body-sm" muted>
                    Body small: Gợi ý phục vụ nóng kèm hành lá chẻ và rau thơm tươi.
                  </Text>
                </div>
                <div className="space-y-2 rounded-[var(--radius-control)] border border-border bg-surface-tint p-4">
                  <Text variant="caption">
                    Tabular Nums (Timer, Calories, Quantities)
                  </Text>
                  <p className="font-sans text-2xl font-semibold tabular-nums text-text-primary">
                    05:00 • 485 kcal • 250 g
                  </p>
                  <Text variant="metadata">
                    Metadata: 90 phút • 4 khẩu phần • Biên tập Cookly
                  </Text>
                </div>
              </div>
            </CardHeader>
          </Card>
        </section>

        <DesignSystemShowcaseClient />
      </Container>
    </section>
  );
}
