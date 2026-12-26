"use client";

import { Search } from "lucide-react";
import { forwardRef, type InputHTMLAttributes } from "react";
import { cn } from "@/lib/cn";
import { IconButton } from "./icon-button";
import { Input } from "./input";

export interface SearchInputProps
  extends Omit<InputHTMLAttributes<HTMLInputElement>, "type"> {
  invalid?: boolean;
  clearLabel?: string;
  onClear?: () => void;
}

export const SearchInput = forwardRef<HTMLInputElement, SearchInputProps>(
  function SearchInput(
    {
      value,
      clearLabel = "Xóa từ khóa tìm kiếm",
      onClear,
      className,
      placeholder = "Tìm công thức, nguyên liệu...",
      ...props
    },
    ref,
  ) {
    const hasValue =
      typeof value === "string" ? value.length > 0 : Boolean(onClear && value);

    return (
      <Input
        ref={ref}
        type="search"
        value={value}
        placeholder={placeholder}
        className={cn(
          "[&::-webkit-search-cancel-button]:appearance-none",
          className,
        )}
        leftIcon={<Search className="h-4 w-4" />}
        rightElement={
          hasValue && onClear ? (
            <IconButton
              preset="close"
              size="sm"
              variant="ghost"
              aria-label={clearLabel}
              onClick={onClear}
            />
          ) : undefined
        }
        {...props}
      />
    );
  },
);
