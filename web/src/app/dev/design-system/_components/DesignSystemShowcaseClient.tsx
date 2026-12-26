"use client";

import { Clock, Flame, Users } from "lucide-react";
import { useState } from "react";
import { Badge, StatusBadge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import {
  Card,
  CardFooter,
  CardHeader,
} from "@/components/ui/card";
import { Checkbox } from "@/components/ui/checkbox";
import { CloudinaryImage } from "@/components/ui/cloudinary-image";
import { EmptyState } from "@/components/ui/empty-state";
import { ErrorState } from "@/components/ui/error-state";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { FormField } from "@/components/ui/form-field";
import { IconButton } from "@/components/ui/icon-button";
import { Input } from "@/components/ui/input";
import { Radio, RadioGroup } from "@/components/ui/radio";
import { SearchInput } from "@/components/ui/search-input";
import { Select } from "@/components/ui/select";
import { RecipeCardSkeleton } from "@/components/ui/skeleton";
import { Textarea } from "@/components/ui/textarea";
import { useToast } from "@/components/ui/toast";
import { Heading, Text } from "@/components/ui/typography";
import {
  PREVIEW_CATEGORIES,
  PREVIEW_RECIPES,
} from "../_fixtures/preview-data";

export function DesignSystemShowcaseClient() {
  const [searchTerm, setSearchTerm] = useState("Phở bò thảo mộc");
  const [isLoadingDemo, setIsLoadingDemo] = useState(false);
  const [isFavoritedDemo, setIsFavoritedDemo] = useState(false);
  const [includeTips, setIncludeTips] = useState(true);
  const [difficultyChoice, setDifficultyChoice] = useState("MEDIUM");
  const { pushToast } = useToast();

  return (
    <div className="space-y-12">
      {/* Buttons & IconButtons */}
      <section aria-labelledby="ds-buttons">
        <div className="mb-4 flex flex-wrap items-end justify-between gap-3">
          <div>
            <Heading variant="section" id="ds-buttons">
              03 • Actions &amp; Icon Controls
            </Heading>
            <Heading variant="h2" className="mt-1">
              Buttons &amp; Accessible IconButtons
            </Heading>
          </div>
          <Button
            variant="outline"
            size="sm"
            onClick={() => setIsLoadingDemo((prev) => !prev)}
          >
            {isLoadingDemo ? "Tắt trạng thái Loading" : "Bật trạng thái Loading"}
          </Button>
        </div>

        <Card variant="elevated">
          <CardHeader className="space-y-6">
            <div className="flex flex-wrap items-center gap-3">
              <Button variant="primary" isLoading={isLoadingDemo} loadingLabel="Đang lưu...">
                Primary (Sage)
              </Button>
              <Button variant="secondary" isLoading={isLoadingDemo} loadingLabel="Đang xử lý...">
                Secondary (Terracotta)
              </Button>
              <Button variant="outline">Outline Surface</Button>
              <Button variant="ghost">Ghost Text</Button>
              <Button variant="danger">Danger Action</Button>
              <Button variant="primary" disabled>
                Disabled
              </Button>
            </div>

            <div className="flex flex-wrap items-center gap-3 border-t border-border pt-5">
              <IconButton preset="search" aria-label="Tìm kiếm công thức" />
              <IconButton
                preset="favorite"
                active={isFavoritedDemo}
                aria-label="Lưu công thức mẫu"
                onClick={() => setIsFavoritedDemo((prev) => !prev)}
              />
              <IconButton preset="share" aria-label="Chia sẻ công thức" />
              <IconButton preset="menu" aria-label="Mở menu điều hướng" />
              <IconButton preset="close" variant="ghost" aria-label="Đóng hộp thoại" />
              <Text variant="metadata" className="ml-2">
                Trạng thái yêu thích mẫu: {isFavoritedDemo ? "Đã lưu" : "Chưa lưu"}
              </Text>
            </div>
          </CardHeader>
        </Card>
      </section>

      {/* Form Elements */}
      <section aria-labelledby="ds-forms">
        <Heading variant="section" id="ds-forms">
          04 • Form Foundation
        </Heading>
        <Heading variant="h2" className="mt-1 mb-4">
          Inputs, Select, Textarea, Checkbox &amp; Radio
        </Heading>

        <Card variant="surface">
          <CardHeader className="grid gap-6 md:grid-cols-2">
            <FormField
              label="Tìm nhanh trên tạp chí"
              htmlFor="ds-search"
              hint="Hỗ trợ xóa nhanh từ khóa tìm kiếm."
            >
              <SearchInput
                id="ds-search"
                value={searchTerm}
                onChange={(event) => setSearchTerm(event.target.value)}
                onClear={() => setSearchTerm("")}
              />
            </FormField>

            <FormField
              label="Tên món ăn"
              htmlFor="ds-recipe-title"
              required
              hint="Tối đa 200 ký tự, ưu tiên tên món tự nhiên."
            >
              <Input
                id="ds-recipe-title"
                defaultValue="Bún thang Hà Nội truyền thống"
              />
            </FormField>

            <FormField
              label="Email tác giả (Minh họa lỗi)"
              htmlFor="ds-email-invalid"
              required
              error="Vui lòng nhập địa chỉ email hợp lệ."
            >
              <Input
                id="ds-email-invalid"
                type="email"
                invalid
                aria-describedby="ds-email-invalid-error"
                defaultValue="khong-hop-le@"
              />
            </FormField>

            <FormField label="Danh mục món ăn" htmlFor="ds-category">
              <Select
                id="ds-category"
                defaultValue="mon-nuoc"
                options={PREVIEW_CATEGORIES.map((item) => ({
                  label: item.name,
                  value: item.slug,
                }))}
              />
            </FormField>

            <FormField
              label="Câu chuyện món ăn"
              htmlFor="ds-story"
              className="md:col-span-2"
            >
              <Textarea
                id="ds-story"
                rows={3}
                defaultValue="Một bát phở ấm sáng cuối tuần với hương quế hồi dịu nhẹ giữ trọn vị bếp nhà."
              />
            </FormField>

            <div className="space-y-3">
              <Checkbox
                label="Hiển thị mẹo nhỏ của đầu bếp trong Cooking Mode"
                description="Hiển thị chú thích nổi màu Butter Yellow theo từng bước."
                checked={includeTips}
                onChange={(event) => setIncludeTips(event.target.checked)}
              />
              <Checkbox label="Tùy chọn bị vô hiệu hóa" disabled />
            </div>

            <RadioGroup legend="Mức độ thực hiện">
              <div className="flex flex-wrap gap-5">
                <Radio
                  name="ds-difficulty"
                  value="EASY"
                  label="Dễ"
                  checked={difficultyChoice === "EASY"}
                  onChange={() => setDifficultyChoice("EASY")}
                />
                <Radio
                  name="ds-difficulty"
                  value="MEDIUM"
                  label="Trung bình"
                  checked={difficultyChoice === "MEDIUM"}
                  onChange={() => setDifficultyChoice("MEDIUM")}
                />
                <Radio
                  name="ds-difficulty"
                  value="HARD"
                  label="Nâng cao"
                  checked={difficultyChoice === "HARD"}
                  onChange={() => setDifficultyChoice("HARD")}
                />
              </div>
            </RadioGroup>
          </CardHeader>
        </Card>
      </section>

      {/* Category & Sample Recipe Cards */}
      <section aria-labelledby="ds-cards">
        <Heading variant="section" id="ds-cards">
          05 • Editorial Cards (Static Preview Fixtures)
        </Heading>
        <Heading variant="h2" className="mt-1 mb-4">
          Category Cards &amp; Recipe Cards
        </Heading>

        <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
          {PREVIEW_CATEGORIES.map((category) => (
            <Card key={category.slug} variant="tint" interactive>
              <CardHeader className="space-y-2 p-5">
                <Badge variant={category.tone} tabularNums>
                  {category.countLabel}
                </Badge>
                <Heading variant="h3">{category.name}</Heading>
                <Text variant="body-sm" muted>
                  {category.note}
                </Text>
              </CardHeader>
            </Card>
          ))}
        </div>

        <div className="mt-6 grid gap-6 md:grid-cols-2 lg:grid-cols-3">
          {PREVIEW_RECIPES.map((recipe) => (
            <Card
              key={recipe.id}
              variant="elevated"
              interactive
              className="flex flex-col overflow-hidden"
            >
              <div className="p-3 pb-0">
                <CloudinaryImage
                  src={recipe.imageUrl}
                  alt={recipe.title}
                  aspectRatio="16/9"
                />
              </div>
              <CardHeader className="flex-1 space-y-2.5 pb-4">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <Badge variant="neutral">{recipe.category}</Badge>
                  <StatusBadge status={recipe.status} />
                </div>
                <Heading variant="h3" className="font-serif">
                  {recipe.title}
                </Heading>
                <Text variant="body-sm" muted>
                  {recipe.summary}
                </Text>
              </CardHeader>
              <CardFooter className="flex flex-wrap items-center justify-between gap-2 text-xs text-text-muted tabular-nums">
                <span className="inline-flex items-center gap-1">
                  <Clock className="h-3.5 w-3.5" aria-hidden="true" />
                  {recipe.cookMinutes} phút
                </span>
                <span className="inline-flex items-center gap-1">
                  <Users className="h-3.5 w-3.5" aria-hidden="true" />
                  {recipe.servings} phần
                </span>
                <span className="inline-flex items-center gap-1">
                  <Flame className="h-3.5 w-3.5" aria-hidden="true" />
                  {recipe.calories} kcal
                </span>
                <StatusBadge status={recipe.difficulty} />
              </CardFooter>
            </Card>
          ))}
        </div>
      </section>

      {/* Feedback, Toasts & Skeletons */}
      <section aria-labelledby="ds-feedback">
        <div className="mb-4 flex flex-wrap items-end justify-between gap-3">
          <div>
            <Heading variant="section" id="ds-feedback">
              06 • Feedback, Skeletons &amp; Toast
            </Heading>
            <Heading variant="h2" className="mt-1">
              Status Presentation &amp; Empty / Error Boundaries
            </Heading>
          </div>
          <div className="flex flex-wrap gap-2">
            <Button
              variant="primary"
              size="sm"
              onClick={() =>
                pushToast({
                  tone: "success",
                  title: "Đã lưu bản nháp",
                  message: "Thông báo toast hoạt động ổn định trong nền.",
                })
              }
            >
              Toast Success
            </Button>
            <Button
              variant="outline"
              size="sm"
              onClick={() =>
                pushToast({
                  tone: "error",
                  title: "Không thể kết nối",
                  message: "Mẫu thông báo lỗi với role alert.",
                })
              }
            >
              Toast Error
            </Button>
          </div>
        </div>

        <div className="space-y-3">
          <FeedbackBanner
            tone="success"
            title="Hoàn tất kiểm tra"
            message="Tài nguyên hiển thị đúng chuẩn màu Warm Modern và độ tương phản WCAG AA."
          />
          <FeedbackBanner
            tone="warning"
            title="Lưu ý tải ảnh"
            message="Ảnh minh họa trên 5 MB sẽ được kiểm tra trước khi tải lên công thức."
          />
          <FeedbackBanner
            tone="error"
            title="Thiếu dữ liệu bắt buộc"
            message="Một số trường bắt buộc trong biểu mẫu chưa hợp lệ."
          />
        </div>

        <div className="mt-6 grid gap-6 md:grid-cols-2">
          <EmptyState
            title="Chưa có công thức phù hợp"
            description="Hãy thử bỏ bớt bộ lọc thời gian nấu hoặc chọn thêm nguyên liệu khác trong gian bếp của bạn."
            action={
              <Button variant="primary" size="sm">
                Xóa bộ lọc
              </Button>
            }
          />
          <ErrorState
            message="Không thể tải dữ liệu tạm thời từ máy chủ. Bạn có thể thử lại ngay bên dưới."
            onRetry={() =>
              pushToast({
                tone: "info",
                message: "Đã kích hoạt hành động thử lại mẫu.",
              })
            }
          />
        </div>

        <div className="mt-6">
          <Heading variant="section" as="h3" className="mb-3">
            Loading Skeleton Preview
          </Heading>
          <div className="grid gap-6 md:grid-cols-2 lg:grid-cols-3">
            <RecipeCardSkeleton />
            <RecipeCardSkeleton />
            <RecipeCardSkeleton />
          </div>
        </div>
      </section>
    </div>
  );
}
