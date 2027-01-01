import { ArrowRight, BookHeart, Mail } from "lucide-react";
import Link from "next/link";
import { Badge } from "@/components/ui/badge";
import { buttonVariants } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { Container } from "@/components/ui/container";
import { Heading, Text } from "@/components/ui/typography";
import { CommunityStoriesLatestPreview } from "./CommunityStoriesLatestPreview";

/**
 * Connects the Homepage to the live Community Showcase (/community) while preserving
 * honest Newsletter non-collection messaging.
 */
export function CommunityAndNewsletterSection() {
  return (
    <section
      aria-label="Cộng đồng thành phẩm và bản tin bếp nhà"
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
                      className="flex h-9 w-9 items-center justify-center rounded-full bg-sage-tint text-sage-ink"
                    >
                      <BookHeart className="h-4.5 w-4.5" />
                    </span>
                    <Badge variant="sage">Góc Thành Phẩm Cộng Đồng</Badge>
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
                    Khám phá hình ảnh thành phẩm thực tế, kinh nghiệm điều chỉnh
                    gia vị và bình luận trao đổi trực tiếp gắn với từng công
                    thức của cộng đồng bếp nhà Cookly.
                  </Text>

                  <CommunityStoriesLatestPreview />
                </div>

                <div className="mt-6 flex flex-wrap items-center justify-between gap-3 border-t border-border pt-4">
                  <Link
                    href="/community"
                    className={buttonVariants({
                      variant: "primary",
                      size: "sm",
                      className: "min-h-11",
                    })}
                  >
                    <span>Khám phá Góc Cộng đồng</span>
                    <ArrowRight className="h-4 w-4" aria-hidden="true" />
                  </Link>

                  <span className="text-xs text-text-muted">
                    Đánh giá 1–5 sao, bình luận 2 cấp &amp; chia sẻ ảnh thành phẩm
                  </span>
                </div>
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
