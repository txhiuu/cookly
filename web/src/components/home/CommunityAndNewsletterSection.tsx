import { BookHeart, Mail } from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { Card, CardContent } from "@/components/ui/card";
import { Container } from "@/components/ui/container";
import { Heading, Text } from "@/components/ui/typography";

/**
 * Honest static teasers for forthcoming Community (Batch 05) and Newsletter capabilities.
 * Intentionally avoids fabricated member quotes/profiles or inert email subscription forms.
 */
export function CommunityAndNewsletterSection() {
  return (
    <section
      aria-label="Cộng đồng và bản tin sắp ra mắt"
      className="border-t border-border bg-background py-12 sm:py-16"
    >
      <Container>
        <div className="grid gap-6 lg:grid-cols-12">
          <div id="community-stories" className="scroll-mt-20 lg:col-span-7">
            <Card variant="surface" className="h-full">
              <CardContent className="flex h-full flex-col justify-between p-6 sm:p-8">
                <div>
                  <div className="flex flex-wrap items-center gap-2.5">
                    <span
                      aria-hidden="true"
                      className="flex h-9 w-9 items-center justify-center rounded-full bg-butter-tint text-on-butter"
                    >
                      <BookHeart className="h-4.5 w-4.5" />
                    </span>
                    <Badge variant="butter">Sắp ra mắt • Batch 05</Badge>
                  </div>

                  <Heading
                    variant="h1"
                    as="h2"
                    id="community-stories-heading"
                    className="mt-4"
                  >
                    Câu chuyện cộng đồng Cookly
                  </Heading>

                  <Text variant="body" muted className="mt-3 text-text-muted">
                    Không gian chia sẻ nhật ký bếp nhà, bí quyết điều chỉnh gia
                    vị và hình ảnh thành phẩm từ các đầu bếp gia đình sẽ chính
                    thức ra mắt khi phân hệ Cộng đồng hoàn thiện ở giai đoạn sau.
                  </Text>
                </div>

                <p className="mt-6 border-t border-border pt-4 text-xs text-text-muted">
                  Tính năng đánh giá, bình luận và đăng câu chuyện món ăn hiện
                  đang trong lộ trình phát triển.
                </p>
              </CardContent>
            </Card>
          </div>

          <div id="newsletter" className="scroll-mt-20 lg:col-span-5">
            <Card variant="tint" className="h-full">
              <CardContent className="flex h-full flex-col justify-between p-6 sm:p-8">
                <div>
                  <div className="flex flex-wrap items-center gap-2.5">
                    <span
                      aria-hidden="true"
                      className="flex h-9 w-9 items-center justify-center rounded-full bg-sage-tint text-sage-ink"
                    >
                      <Mail className="h-4.5 w-4.5" />
                    </span>
                    <Badge variant="neutral">Sắp ra mắt</Badge>
                  </div>

                  <Heading
                    variant="h2"
                    as="h2"
                    id="newsletter-heading"
                    className="mt-4"
                  >
                    Bản tin gợi ý vào bếp
                  </Heading>

                  <Text variant="body-sm" muted className="mt-3 text-text-muted">
                    Tổng hợp thực đơn tuần và công thức mới được biên tập dành
                    riêng cho gian bếp ấm cúng của bạn.
                  </Text>
                </div>

                <div className="mt-6 rounded-[var(--radius-control)] border border-border bg-surface px-4 py-3 text-xs leading-relaxed text-text-muted">
                  <span className="font-semibold text-text-primary">
                    Thông báo:
                  </span>{" "}
                  Tính năng đăng ký nhận bản tin qua email hiện chưa mở và không
                  thu thập địa chỉ email trong phiên bản này.
                </div>
              </CardContent>
            </Card>
          </div>
        </div>
      </Container>
    </section>
  );
}
