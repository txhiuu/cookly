import { Suspense } from "react";
import {
  CategoryDiscoverySection,
  CategoryDiscoverySkeleton,
} from "@/components/home/CategoryDiscoverySection";
import { CommunityAndNewsletterSection } from "@/components/home/CommunityAndNewsletterSection";
import { EditorialRecipeRowSkeleton } from "@/components/home/EditorialRecipeRowSection";
import {
  FeaturedRecipesSection,
  FeaturedRecipesSkeleton,
} from "@/components/home/FeaturedRecipesSection";
import { HomepageHero } from "@/components/home/HomepageHero";
import {
  EasyRecipesSection,
  QuickRecipesSection,
} from "@/components/home/RecipeDiscoverySections";

export default function HomePage() {
  return (
    <>
      <HomepageHero />

      <Suspense fallback={<FeaturedRecipesSkeleton />}>
        <FeaturedRecipesSection />
      </Suspense>

      <Suspense fallback={<CategoryDiscoverySkeleton />}>
        <CategoryDiscoverySection />
      </Suspense>

      <Suspense
        fallback={
          <EditorialRecipeRowSkeleton
            id="easy-recipes"
            ariaLabel="Đang tải Gợi ý dễ nấu mỗi ngày"
          />
        }
      >
        <EasyRecipesSection />
      </Suspense>

      <Suspense
        fallback={
          <EditorialRecipeRowSkeleton
            id="quick-recipes"
            ariaLabel="Đang tải Vào bếp nhanh dưới 30 phút"
            tint
          />
        }
      >
        <QuickRecipesSection />
      </Suspense>

      <CommunityAndNewsletterSection />
    </>
  );
}
