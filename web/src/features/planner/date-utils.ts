/**
 * Timezone-safe YYYY-MM-DD calendar LocalDate helpers and ISO Monday-Sunday week utilities.
 * Never converts LocalDate strings through `Date.toISOString()` on local midnight dates.
 */

export const MAX_PLANNER_RANGE_DAYS = 31;

const LOCAL_DATE_PATTERN = /^(\d{4})-(\d{2})-(\d{2})$/;
const MS_PER_DAY = 86_400_000;

const WEEKDAY_NAMES_VI: Record<number, string> = {
  0: "Chủ Nhật",
  1: "Thứ Hai",
  2: "Thứ Ba",
  3: "Thứ Tư",
  4: "Thứ Năm",
  5: "Thứ Sáu",
  6: "Thứ Bảy",
};

export interface LocalDateParts {
  year: number;
  month: number;
  day: number;
}

export interface IsoWeekDayInfo {
  date: string;
  weekdayIndex: number;
  weekdayLabel: string;
  shortDateLabel: string;
  isToday: boolean;
}

export function parseLocalDateParts(raw: string): LocalDateParts | null {
  const trimmed = raw.trim();
  const match = LOCAL_DATE_PATTERN.exec(trimmed);
  if (!match) {
    return null;
  }
  const year = Number.parseInt(match[1], 10);
  const month = Number.parseInt(match[2], 10);
  const day = Number.parseInt(match[3], 10);
  if (month < 1 || month > 12 || day < 1 || day > 31) {
    return null;
  }
  const utcDate = new Date(Date.UTC(year, month - 1, day));
  if (
    utcDate.getUTCFullYear() !== year ||
    utcDate.getUTCMonth() !== month - 1 ||
    utcDate.getUTCDate() !== day
  ) {
    return null;
  }
  return { year, month, day };
}

export function isValidLocalDateString(raw: string): boolean {
  return parseLocalDateParts(raw) !== null;
}

export function formatUtcDateParts(utcDate: Date): string {
  const y = String(utcDate.getUTCFullYear()).padStart(4, "0");
  const m = String(utcDate.getUTCMonth() + 1).padStart(2, "0");
  const d = String(utcDate.getUTCDate()).padStart(2, "0");
  return `${y}-${m}-${d}`;
}

export function getLocalTodayDateString(referenceNow: Date = new Date()): string {
  const y = String(referenceNow.getFullYear()).padStart(4, "0");
  const m = String(referenceNow.getMonth() + 1).padStart(2, "0");
  const d = String(referenceNow.getDate()).padStart(2, "0");
  return `${y}-${m}-${d}`;
}

function toUtcMidnightMs(parts: LocalDateParts): number {
  return Date.UTC(parts.year, parts.month - 1, parts.day);
}

export function addDaysLocalDate(baseIsoDate: string, deltaDays: number): string {
  const parts = parseLocalDateParts(baseIsoDate);
  if (!parts) {
    throw new Error(`Invalid local date: ${baseIsoDate}`);
  }
  const shifted = new Date(Date.UTC(parts.year, parts.month - 1, parts.day + deltaDays));
  return formatUtcDateParts(shifted);
}

export function getIsoWeekMonday(isoDate: string): string {
  const parts = parseLocalDateParts(isoDate);
  if (!parts) {
    throw new Error(`Invalid local date: ${isoDate}`);
  }
  const utc = new Date(toUtcMidnightMs(parts));
  const dayOfWeek = utc.getUTCDay(); // 0 (Sun) .. 6 (Sat)
  const deltaToMonday = dayOfWeek === 0 ? -6 : 1 - dayOfWeek;
  return addDaysLocalDate(isoDate, deltaToMonday);
}

export function getIsoWeekRange(anchorIsoDate: string): {
  fromDate: string;
  toDate: string;
} {
  const monday = getIsoWeekMonday(anchorIsoDate);
  return {
    fromDate: monday,
    toDate: addDaysLocalDate(monday, 6),
  };
}

export function diffDaysInclusive(fromDate: string, toDate: string): number | null {
  const fromParts = parseLocalDateParts(fromDate);
  const toParts = parseLocalDateParts(toDate);
  if (!fromParts || !toParts) {
    return null;
  }
  return Math.round((toUtcMidnightMs(toParts) - toUtcMidnightMs(fromParts)) / MS_PER_DAY) + 1;
}

export function validatePlannerDateRange(
  fromDate: string,
  toDate: string,
): string | null {
  const fromParts = parseLocalDateParts(fromDate);
  const toParts = parseLocalDateParts(toDate);
  if (!fromParts || !toParts) {
    return "Vui lòng chọn ngày bắt đầu và ngày kết thúc hợp lệ (YYYY-MM-DD).";
  }
  const days = diffDaysInclusive(fromDate, toDate);
  if (days === null || days < 1) {
    return "Ngày bắt đầu không được lớn hơn ngày kết thúc.";
  }
  if (days > MAX_PLANNER_RANGE_DAYS) {
    return `Khoảng thời gian lập thực đơn tối đa là ${MAX_PLANNER_RANGE_DAYS} ngày.`;
  }
  return null;
}

export function buildIsoWeekDays(
  mondayIsoDate: string,
  todayIsoDate: string = getLocalTodayDateString(),
): IsoWeekDayInfo[] {
  const normalizedMonday = getIsoWeekMonday(mondayIsoDate);
  const days: IsoWeekDayInfo[] = [];

  for (let offset = 0; offset < 7; offset += 1) {
    const date = addDaysLocalDate(normalizedMonday, offset);
    const parts = parseLocalDateParts(date)!;
    const weekdayIndex = new Date(toUtcMidnightMs(parts)).getUTCDay();
    days.push({
      date,
      weekdayIndex,
      weekdayLabel: WEEKDAY_NAMES_VI[weekdayIndex] ?? "",
      shortDateLabel: formatShortDateVi(date),
      isToday: date === todayIsoDate,
    });
  }
  return days;
}

export function formatShortDateVi(isoDate: string | null | undefined): string {
  if (!isoDate) {
    return "—";
  }
  const parts = parseLocalDateParts(isoDate);
  if (!parts) {
    return isoDate;
  }
  return `${String(parts.day).padStart(2, "0")}/${String(parts.month).padStart(2, "0")}`;
}

export function formatFullDateVi(isoDate: string | null | undefined): string {
  if (!isoDate) {
    return "—";
  }
  const parts = parseLocalDateParts(isoDate);
  if (!parts) {
    return isoDate;
  }
  return `${String(parts.day).padStart(2, "0")}/${String(parts.month).padStart(2, "0")}/${parts.year}`;
}

export function formatDateRangeLabelVi(
  fromDate: string | null | undefined,
  toDate: string | null | undefined,
): string {
  if (!fromDate && !toDate) {
    return "Không giới hạn ngày";
  }
  if (fromDate && toDate) {
    return `${formatShortDateVi(fromDate)} – ${formatShortDateVi(toDate)}`;
  }
  return fromDate ? `Từ ${formatShortDateVi(fromDate)}` : `Đến ${formatShortDateVi(toDate)}`;
}
