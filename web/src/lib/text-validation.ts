const HTML_TAG_PATTERN = /<\s*\/?\s*[a-zA-Z!][^>]*>/;
const JAVASCRIPT_URI_PATTERN = /javascript\s*:/i;

/**
 * Checks plain-text form input against Backend `rejectHtmlMarkup` constraints
 * without silently mutating user text.
 */
export function validatePlainTextInput(
  rawValue: string,
  options: {
    fieldLabel: string;
    required?: boolean;
    minLength?: number;
    maxLength: number;
  },
): string | null {
  const trimmed = rawValue.trim();

  if (options.required && !trimmed) {
    return `Vui lòng nhập ${options.fieldLabel}.`;
  }

  if (
    trimmed &&
    typeof options.minLength === "number" &&
    trimmed.length < options.minLength
  ) {
    return `${options.fieldLabel} phải có ít nhất ${options.minLength} ký tự.`;
  }

  if (trimmed.length > options.maxLength) {
    return `${options.fieldLabel} không được vượt quá ${options.maxLength} ký tự.`;
  }

  if (
    trimmed &&
    (HTML_TAG_PATTERN.test(trimmed) || JAVASCRIPT_URI_PATTERN.test(trimmed))
  ) {
    return `${options.fieldLabel} không được chứa thẻ HTML hoặc lệnh script.`;
  }

  return null;
}
