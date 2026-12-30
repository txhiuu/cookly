/* CONTROLLED DESIGN FIXTURE — NOT LIVE PRODUCTION DATA.
   Tên field khớp DTO Backend: RecipeDetailResponse, ModerationLogResponse, UserResponse.
   Field bắt đầu bằng "_" là trạng thái nội bộ của mô phỏng (ví dụ _etag mô phỏng HTTP ETag header từ server, KHÔNG suy từ version), không nằm trong JSON body DTO. */
(function () {
  const art = (a, b) => "data:image/svg+xml," + encodeURIComponent(
    `<svg xmlns="http://www.w3.org/2000/svg" width="640" height="360"><rect width="640" height="360" fill="${a}"/><circle cx="320" cy="180" r="120" fill="#fff"/><circle cx="320" cy="180" r="84" fill="${b}"/><text x="320" y="340" font-size="20" text-anchor="middle" font-family="sans-serif" fill="#302D27">Ảnh mẫu (fixture)</text></svg>`);
  const PALETTE = [["#EEF2EB", "#87977A"], ["#FBECE4", "#D9825B"], ["#FBF4DC", "#F0D58B"]];

  const categories = [
    { id: "cat-1", code: "MON_NUOC", name: "Món nước", slug: "mon-nuoc" },
    { id: "cat-2", code: "MON_CHINH", name: "Món chính", slug: "mon-chinh" },
    { id: "cat-3", code: "KHAI_VI", name: "Khai vị", slug: "khai-vi" },
    { id: "cat-4", code: "TRANG_MIENG", name: "Tráng miệng", slug: "trang-mieng" },
  ];
  const catalog = [
    { id: "ing-1", name: "Thịt bò", allowedUnits: ["g", "kg"] },
    { id: "ing-2", name: "Bánh phở", allowedUnits: ["g", "gói"] },
    { id: "ing-3", name: "Hành tây", allowedUnits: ["củ", "g"] },
    { id: "ing-4", name: "Nước mắm", allowedUnits: ["ml", "thìa canh"] },
    { id: "ing-5", name: "Trứng gà", allowedUnits: ["quả"] },
  ];

  const user = (id, fullName, username, email, roles, status, verified, created, login) => ({
    id, email, username, fullName, avatarUrl: null, bio: null, status,
    emailVerified: verified, emailVerifiedAt: verified ? created : null, lastLoginAt: login,
    roles, createdAt: created, updatedAt: login || created,
  });
  const users = [
    user("u-1", "Trần Quản Trị", "admin.demo", "admin@example.test", ["ADMIN", "USER"], "ACTIVE", true, "2026-08-01T02:00:00Z", "2026-12-27T01:10:00Z"),
    user("u-2", "Lê Biên Tập", "editor.demo", "editor@example.test", ["ADMIN"], "ACTIVE", true, "2026-08-12T02:00:00Z", "2026-12-26T09:00:00Z"),
    user("u-3", "Nguyễn Minh Anh", "minhanh", "minhanh@example.test", ["USER"], "ACTIVE", true, "2026-09-03T03:00:00Z", "2026-12-25T12:30:00Z"),
    user("u-4", "Phạm Gia Huy", "giahuy", "giahuy@example.test", ["USER"], "LOCKED", true, "2026-09-10T03:00:00Z", "2026-11-02T08:00:00Z"),
    user("u-5", "Võ Thu Hà", "thuha", "thuha@example.test", ["USER"], "ACTIVE", false, "2026-10-01T03:00:00Z", null),
    user("u-6", "Đặng Quốc Bảo", "quocbao", "quocbao@example.test", ["USER"], "DISABLED", false, "2026-10-05T03:00:00Z", null),
    user("u-7", "Hoàng Lan Chi", "lanchi", "lanchi@example.test", ["USER"], "ACTIVE", true, "2026-10-11T03:00:00Z", "2026-12-20T02:00:00Z"),
    user("u-8", "Bùi Đức Long", "duclong", "duclong@example.test", ["USER"], "ACTIVE", true, "2026-10-18T03:00:00Z", "2026-12-18T02:00:00Z"),
    user("u-9", "Đỗ Khánh Vy", "khanhvy", "khanhvy@example.test", ["USER"], "ACTIVE", true, "2026-11-01T03:00:00Z", "2026-12-22T02:00:00Z"),
    user("u-10", "Ngô Tuấn Kiệt", "tuankiet", "tuankiet@example.test", ["USER"], "ACTIVE", false, "2026-11-09T03:00:00Z", null),
    user("u-11", "Mai Phương Thảo", "phuongthao", "phuongthao.tai-khoan-co-dia-chi-rat-dai@example.test", ["USER"], "ACTIVE", true, "2026-11-20T03:00:00Z", "2026-12-24T02:00:00Z"),
    user("u-12", "Trịnh Văn Nam", null, "vannam@example.test", ["USER"], "ACTIVE", true, "2026-12-02T03:00:00Z", "2026-12-23T02:00:00Z"),
  ];
  const brief = (id) => { const u = users.find((x) => x.id === id); return { id: u.id, username: u.username, fullName: u.fullName, avatarUrl: null, bio: null }; };

  const SEED = [
    ["Phở bò Hà Nội", 0, "PENDING_REVIEW", "USER_SUBMISSION", "u-3", "MEDIUM"],
    ["Cá kho tộ miền Tây", 1, "PENDING_REVIEW", "IMPORT", "u-2", "MEDIUM"],
    ["Gỏi cuốn tôm thịt", 2, "PENDING_REVIEW", "USER_SUBMISSION", "u-7", "EASY"],
    ["Bún chả than hoa", 1, "PUBLISHED", "MANUAL", "u-1", "MEDIUM"],
    ["Chè hạt sen long nhãn", 3, "PUBLISHED", "MANUAL", "u-2", "EASY"],
    ["Canh chua cá lóc", 0, "DRAFT", "MANUAL", "u-1", "EASY"],
    ["Thịt kho trứng", 1, "REJECTED", "USER_SUBMISSION", "u-8", "EASY"],
    ["Bánh xèo giòn rụm kiểu miền Trung ăn kèm rau rừng", 1, "PUBLISHED", "IMPORT", "u-2", "HARD"],
    ["Nộm đu đủ bò khô", 2, "ARCHIVED", "MANUAL", "u-1", "EASY"],
    ["Bò lúc lắc", 1, "PUBLISHED", "MANUAL", "u-1", "EASY"],
    ["Miến gà măng khô", 0, "DRAFT", "IMPORT", "u-2", "MEDIUM"],
    ["Sườn xào chua ngọt", 1, "PUBLISHED", "USER_SUBMISSION", "u-9", "EASY"],
    ["Bánh flan cà phê", 3, "PUBLISHED", "MANUAL", "u-2", "MEDIUM"],
    ["Cháo sườn sụn", 0, "DRAFT", "USER_SUBMISSION", "u-11", "EASY"],
  ];

  const ETAGS = [
    "8f3a9c12", "4b7e20d1", "c519a804", "7d02e61b", "e384b920", "1a6c5f9e", "9d41b3c7",
    "5e28f0a4", "b607c3e9", "3c95d182", "f142a7b6", "608ec431", "2b79f50d", "a9318e64"
  ];
  const altEtags = (id, idx) => `"cookly-${id}-${ETAGS[(idx + 7) % ETAGS.length]}"`;
  const logs = {};
  const recipes = SEED.map(([title, c, status, sourceType, authorId, difficulty], i) => {
    const n = i + 1, id = "r-" + n, day = String(n).padStart(2, "0");
    const createdAt = `2026-12-${day}T03:00:00Z`;
    const slug = title.normalize("NFD").replace(/[\u0300-\u036f]/g, "").replace(/đ/gi, "d").toLowerCase().replace(/[^a-z0-9]+/g, "-").replace(/^-|-$/g, "");
    const [a, b] = PALETTE[i % 3];
    const reviewed = ["PUBLISHED", "REJECTED", "ARCHIVED"].includes(status);
    const incomplete = title === "Cháo sườn sụn";
    const r = {
      id, recipeCode: "RCP-" + String(1000 + n), title, slug,
      summary: "Công thức mẫu dùng cho thiết kế: hương vị gia đình, nguyên liệu dễ tìm.",
      description: "Mô tả mẫu. Sơ chế kỹ, nêm vừa phải và giữ lửa ổn định để món ăn tròn vị.",
      category: categories[c], author: brief(authorId), difficulty,
      prepTimeMinutes: 20, cookTimeMinutes: 30 + i * 5, totalTimeMinutes: 50 + i * 5, servings: 4,
      status, sourceType,
      reviewedBy: reviewed ? brief("u-1") : null, reviewedAt: reviewed ? createdAt : null,
      rejectionReason: status === "REJECTED" ? "Thiếu định lượng nước dừa và thời gian kho. Vui lòng bổ sung." : null,
      publishedAt: status === "PUBLISHED" ? createdAt : null, archivedAt: status === "ARCHIVED" ? createdAt : null,
      createdAt, updatedAt: createdAt, version: (i % 4) + 1, _etag: `"cookly-${id}-${ETAGS[i % ETAGS.length]}"`, _altEtagSeq: 0,
      ingredients: [
        { id: id + "-i1", ingredientId: "ing-1", ingredientName: "Thịt bò", groupName: "Phần chính", quantity: 500, unit: "g", preparationNote: "thái mỏng", optional: false, sortOrder: 0 },
        { id: id + "-i2", ingredientId: "ing-4", ingredientName: "Nước mắm", groupName: "Gia vị", quantity: 30, unit: "ml", preparationNote: null, optional: false, sortOrder: 1 },
        { id: id + "-i3", ingredientId: null, ingredientName: "Rau thơm", groupName: "Gia vị", quantity: null, unit: null, preparationNote: "tùy khẩu vị", optional: true, sortOrder: 2 },
      ],
      cookingSteps: incomplete ? [] : [
        { id: id + "-s1", stepNumber: 1, title: "Sơ chế", instruction: "Rửa sạch nguyên liệu, để ráo rồi ướp gia vị trong 20 phút.", durationSeconds: 1200, tip: "Ướp trong ngăn mát nếu trời nóng." },
        { id: id + "-s2", stepNumber: 2, title: "Nấu", instruction: "Đun lửa vừa, hớt bọt và nêm lại trước khi tắt bếp.", durationSeconds: 1800, tip: null },
      ],
      images: incomplete ? [] : [
        { id: id + "-m1", imageType: "COVER", cookingStepId: null, stepNumber: null, cloudinaryPublicId: `cookly/fixture/${id}-cover`, imageUrl: art(a, b), altText: "Ảnh bìa " + title, primary: true, sortOrder: 0 },
        { id: id + "-m2", imageType: "STEP", cookingStepId: id + "-s1", stepNumber: 1, cloudinaryPublicId: `cookly/fixture/${id}-step1`, imageUrl: art(b, a), altText: "Bước sơ chế", primary: false, sortOrder: 1 },
      ],
      nutrition: incomplete ? null : { calories: 420, proteinG: 28.5, carbsG: 40, fatG: 14, fiberG: 3.2, sugarG: 6, sodiumMg: 820, servingUnit: "1 tô" },
      tags: [{ id: "t-1", name: "Gia đình", slug: "gia-dinh" }],
      _deleted: false,
    };
    const log = (action, fromStatus, toStatus, who, reason, k) => ({ id: `${id}-l${k}`, recipeId: id, actor: brief(who), action, fromStatus, toStatus, reason, createdAt: `2026-12-${day}T0${3 + k}:00:00Z` });
    const list = [log(sourceType === "IMPORT" ? "IMPORT_CREATE" : "CREATE", null, "DRAFT", authorId, null, 0)];
    if (status !== "DRAFT") list.unshift(log("SUBMIT_REVIEW", "DRAFT", "PENDING_REVIEW", authorId, null, 1));
    if (status === "PUBLISHED" || status === "ARCHIVED") list.unshift(log("PUBLISH", "PENDING_REVIEW", "PUBLISHED", "u-1", null, 2));
    if (status === "REJECTED") list.unshift(log("REJECT", "PENDING_REVIEW", "REJECTED", "u-1", r.rejectionReason, 2));
    if (status === "ARCHIVED") list.unshift(log("ARCHIVE", "PUBLISHED", "ARCHIVED", "u-1", null, 3));
    logs[id] = list;
    return r;
  });
  const gone = recipes[13 - 3]; /* Miến gà măng khô */
  gone._deleted = true;
  logs[gone.id].unshift({ id: gone.id + "-d", recipeId: gone.id, actor: brief("u-1"), action: "SOFT_DELETE", fromStatus: "DRAFT", toStatus: "DRAFT", reason: null, createdAt: "2026-12-12T08:00:00Z" });

  window.FIX = { categories, catalog, users, recipes, logs, brief, art, currentUserId: "u-1", nextEtag: (r) => { r._altEtagSeq = (r._altEtagSeq || 0) + 1; const hex = ((r._altEtagSeq * 2654435761) >>> 0).toString(16).padStart(8, "0"); return `"cookly-${r.id}-${hex}"`; } };
})();
