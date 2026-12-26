import { CloudinaryImage } from "@/components/ui/cloudinary-image";
import { Container } from "@/components/ui/container";
import { Heading, Text } from "@/components/ui/typography";
import { HeroSearchAndActions } from "./HeroSearchAndActions";

export function HomepageHero() {
  return (
    <section
      aria-labelledby="homepage-hero-heading"
      className="border-b border-border bg-background py-10 sm:py-14 lg:py-18"
    >
      <Container>
        <div className="grid items-center gap-8 lg:grid-cols-12 lg:gap-12">
          <div className="lg:col-span-6">
            <p className="typo-section text-sage-ink">
              COOKLY • Mỗi món ngon – Một câu chuyện
            </p>
            <Heading
              as="h1"
              variant="display"
              id="homepage-hero-heading"
              className="mt-3"
            >
              Biến căn bếp nhỏ thành thế giới món ngon
            </Heading>
            <Text variant="body-lg" muted className="mt-4 max-w-xl text-text-muted">
              Khám phá hàng ngàn công thức, tìm cảm hứng và bắt đầu nấu những
              món ăn tuyệt vời mỗi ngày.
            </Text>

            <HeroSearchAndActions />
          </div>

          <div className="lg:col-span-6">
            <figure className="rounded-[var(--radius-panel)] border border-border bg-surface p-3 shadow-soft sm:p-4">
              <CloudinaryImage
                src="/images/hero-pho-bo.webp"
                alt="Tô phở bò Hà Nội nóng hổi với thịt bò tái chín, bánh phở mềm, hành lá, rau thơm và chanh tươi trên bàn gỗ ấm"
                fallbackLabel="Phở bò Hà Nội • Chưa tải được ảnh món ăn"
                aspectRatio="4/3"
                priority
                sizes="(max-width: 1024px) 100vw, 48vw"
                containerClassName="w-full"
              />
              <figcaption className="mt-3 flex flex-wrap items-center justify-between gap-2 px-1 text-xs text-text-muted">
                <span className="font-medium text-text-primary">
                  Phở bò Hà Nội — Hương vị truyền thống buổi sáng
                </span>
                <span>Món ngon mở đầu ngày mới</span>
              </figcaption>
            </figure>
          </div>
        </div>
      </Container>
    </section>
  );
}
