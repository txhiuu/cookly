"use client";

import { ArrowDownRight } from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState, type FormEvent } from "react";
import { Button, buttonVariants } from "@/components/ui/button";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { SearchInput } from "@/components/ui/search-input";
import {
  buildSearchHref,
  MAX_RECIPE_SEARCH_QUERY_LENGTH,
  validateSearchKeyword,
} from "@/features/recipes/recipe-directory-params";

export function HeroSearchAndActions() {
  const router = useRouter();
  const [searchValue, setSearchValue] = useState("");
  const [noticeMessage, setNoticeMessage] = useState<string | null>(null);
  const [noticeTone, setNoticeTone] = useState<"info" | "error">("info");

  const scrollToFeaturedRecipes = () => {
    const target = document.getElementById("featured-recipes");
    if (target && typeof target.scrollIntoView === "function") {
      target.scrollIntoView({ behavior: "smooth", block: "start" });
    }
  };

  const handleSearchSubmit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const validation = validateSearchKeyword(searchValue);
    if (!validation.ok) {
      setNoticeMessage(validation.errorMessage);
      setNoticeTone(validation.reason === "TOO_LONG" ? "error" : "info");
      return;
    }

    setNoticeMessage(null);
    router.push(buildSearchHref({ q: validation.normalized }));
  };

  return (
    <div className="mt-7 space-y-5">
      <form
        role="search"
        aria-label="Tìm kiếm công thức nấu ăn"
        onSubmit={handleSearchSubmit}
        className="w-full"
      >
        <label htmlFor="hero-search-input" className="sr-only">
          Tìm kiếm công thức hoặc nguyên liệu
        </label>
        <div className="flex flex-col gap-2.5 sm:flex-row sm:items-center">
          <div className="min-w-0 flex-1">
            <SearchInput
              id="hero-search-input"
              name="q"
              value={searchValue}
              maxLength={MAX_RECIPE_SEARCH_QUERY_LENGTH}
              onChange={(event) => {
                setSearchValue(event.target.value);
                if (noticeMessage) {
                  setNoticeMessage(null);
                }
              }}
              onClear={() => {
                setSearchValue("");
                setNoticeMessage(null);
              }}
              placeholder="Bạn muốn nấu món gì hôm nay?"
              aria-label="Bạn muốn nấu món gì hôm nay?"
            />
          </div>
          <Button
            type="submit"
            variant="primary"
            size="md"
            className="w-full shrink-0 sm:w-auto"
          >
            Tìm công thức
          </Button>
        </div>
      </form>

      {noticeMessage && (
        <FeedbackBanner tone={noticeTone} message={noticeMessage} />
      )}

      <div className="flex flex-wrap items-center gap-3">
        <Button
          type="button"
          variant="primary"
          size="md"
          rightIcon={<ArrowDownRight className="h-4 w-4" />}
          onClick={scrollToFeaturedRecipes}
        >
          Khám phá công thức
        </Button>

        <Link
          href="/recipes/new"
          className={buttonVariants({ variant: "secondary", size: "md" })}
        >
          Chia sẻ công thức
        </Link>
      </div>
    </div>
  );
}
