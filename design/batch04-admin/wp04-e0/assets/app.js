/* Prototype thiết kế WP04-E0. Không gọi Backend: mọi "request" được mô phỏng trên fixture. */
(function () {
  "use strict";
  const F = window.FIX;
  const $ = (s, el = document) => el.querySelector(s);
  const esc = (v) => String(v ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
  const fmt = (iso) => (iso ? new Date(iso).toLocaleString("vi-VN", { day: "2-digit", month: "2-digit", year: "numeric", hour: "2-digit", minute: "2-digit" }) : "—");
  const me = () => F.users.find((u) => u.id === F.currentUserId);

  const STATUS = { DRAFT: ["", "Bản nháp"], PENDING_REVIEW: ["butter", "Chờ duyệt"], PUBLISHED: ["sage", "Đã xuất bản"], REJECTED: ["danger", "Từ chối"], ARCHIVED: ["outline", "Đã lưu trữ"] };
  const USTATUS = { ACTIVE: ["sage", "Hoạt động"], LOCKED: ["butter", "Đã khóa"], DISABLED: ["danger", "Vô hiệu hóa"] };
  const SOURCE = { MANUAL: "Thủ công", IMPORT: "Nhập file", USER_SUBMISSION: "Cộng đồng" };
  const LEVEL = { EASY: "Dễ", MEDIUM: "Trung bình", HARD: "Nâng cao" };
  const ACTION = { CREATE: "Tạo mới", SUBMIT_REVIEW: "Gửi duyệt", EDIT: "Chỉnh sửa", PUBLISH: "Xuất bản", REJECT: "Từ chối", ARCHIVE: "Lưu trữ", UNARCHIVE: "Bỏ lưu trữ", RESTORE: "Khôi phục", SOFT_DELETE: "Xóa mềm", IMPORT_CREATE: "Tạo từ file", IMPORT_UPDATE: "Cập nhật từ file" };
  const badge = (cls, text) => `<span class="badge ${cls}">${esc(text)}</span>`;
  const sBadge = (r) => (r._deleted ? badge("danger", "Đã xóa mềm") : "") + " " + badge(...STATUS[r.status]);
  const roleBadges = (u) => u.roles.map((x) => badge(x === "ADMIN" ? "terra" : "outline", x)).join(" ");
  const person = (p) => (p ? esc(p.fullName) : "—");
  const cover = (r) => (r.images.find((i) => i.imageType === "COVER") || r.images[0] || {}).imageUrl;
  const thumb = (r) => (cover(r) ? `<img class="thumb" src="${cover(r)}" alt="">` : `<span class="thumb" aria-hidden="true"></span>`);

  const blankRecipeFilters = () => ({ q: "", status: "", sourceType: "", category: "", difficulty: "", maxCookTime: "", maxCalories: "", tag: "", authorId: "", includeDeleted: false, sort: "createdAt,desc", page: 0, size: 10 });
  const blankUserFilters = () => ({ q: "", status: "", role: "", emailVerified: "", sort: "createdAt,desc", page: 0, size: 10 });
  let keySeq = 0;
  const nextKey = (p) => `${p}-${++keySeq}`;
  const state = { view: "ready", submit: "ok", rf: blankRecipeFilters(), uf: blankUserFilters(), qf: { page: 0, size: 10 }, reasons: {}, fetchedEtags: {}, reloaded: "", payloadOpen: false, hf: { page: 0, size: 5 }, open: {}, draft: null, hash: "" };

  /* ---------- Toast, overlay, menu ---------- */
  function toast(msg) {
    const t = document.createElement("div");
    t.className = "toast";
    t.textContent = msg;
    $("#toasts").appendChild(t);
    setTimeout(() => t.remove(), 4500);
  }
  const FOCUSABLE = 'a[href],button:not(:disabled),input:not(:disabled),select:not(:disabled),textarea:not(:disabled),[tabindex="0"]';
  function trap(e, box) {
    const items = [...box.querySelectorAll(FOCUSABLE)].filter((n) => n.offsetParent !== null);
    if (!items.length) return;
    const first = items[0], last = items[items.length - 1];
    if (e.shiftKey && document.activeElement === first) { e.preventDefault(); last.focus(); }
    else if (!e.shiftKey && document.activeElement === last) { e.preventDefault(); first.focus(); }
  }
  let dlg = null;
  function closeDialog(restore = true) {
    if (!dlg) return;
    const { el, from } = dlg;
    dlg = null;
    el.remove();
    document.body.classList.remove("locked");
    $("#shell").inert = false;
    if (restore && from && document.contains(from)) from.focus();
  }
  function dialog({ title, body, confirm, cancel = "Hủy", tone = "primary", alert = false, onConfirm, onCancel, from }) {
    const origin = from || (dlg && dlg.from) || document.activeElement;
    closeDialog(false);
    closeMenu(false);
    const el = document.createElement("div");
    el.className = "overlay";
    el.innerHTML = `<div class="dialog" role="${alert ? "alertdialog" : "dialog"}" aria-modal="true" aria-labelledby="dlg-t" aria-describedby="dlg-d">
      <div class="dialog-body"><h2 id="dlg-t">${esc(title)}</h2><div id="dlg-d" class="stack">${body}</div></div>
      <div class="dialog-foot">${cancel ? `<button type="button" class="btn btn-outline" data-d="cancel">${esc(cancel)}</button>` : ""}
      ${confirm ? `<button type="button" class="btn btn-${tone}" data-d="ok">${esc(confirm)}</button>` : ""}</div></div>`;
    $("#overlay-root").appendChild(el);
    document.body.classList.add("locked");
    $("#shell").inert = true;
    dlg = { el, from: origin, cancel: () => { closeDialog(); if (onCancel) onCancel(); } };
    el.addEventListener("click", (e) => {
      const b = e.target.closest("[data-d]");
      if (!b) return;
      if (b.dataset.d === "cancel") dlg.cancel();
      else if (onConfirm) onConfirm(el, b);
    });
    (el.querySelector("textarea") || el.querySelector('[data-d="cancel"]') || el.querySelector("button")).focus();
    return el;
  }
  let menu = null;
  function closeMenu(restore = true) {
    if (!menu) return;
    const { el, from } = menu;
    menu = null;
    el.remove();
    from.setAttribute("aria-expanded", "false");
    if (restore) from.focus();
  }
  function openMenu(btn, items) {
    closeMenu(false);
    const el = document.createElement("div");
    el.className = "menu";
    el.setAttribute("role", "menu");
    el.innerHTML = items.map((i) => (i === "-" ? "<hr>" : `<button type="button" role="menuitem" class="btn btn-ghost ${i.danger ? "danger" : ""}" data-action="${i.action}" data-id="${i.id}">${esc(i.label)}</button>`)).join("");
    document.body.appendChild(el);
    const r = btn.getBoundingClientRect();
    const h = el.offsetHeight, w = el.offsetWidth;
    el.style.left = Math.max(8, Math.min(r.right - w, innerWidth - w - 8)) + "px";
    el.style.top = Math.max(8, r.bottom + h + 8 > innerHeight ? r.top - h - 4 : r.bottom + 4) + "px";
    btn.setAttribute("aria-expanded", "true");
    menu = { el, from: btn };
    el.querySelector("button").focus();
  }

  /* ---------- Sidebar ---------- */
  function renderSidebar(route) {
    const forbidden = state.view === "forbidden";
    const u = forbidden ? F.users[2] : me();
    const item = (href, label, active) => `<a class="nav-item" href="${href}" ${active ? 'aria-current="page"' : ""}>${label}</a>`;
    const off = (label, tag) => `<span class="nav-item disabled" aria-disabled="true">${label}<span class="badge plain">${tag}</span></span>`;
    $("#sidebar").innerHTML = `<div class="brand"><div><strong>COOKLY</strong><span>Admin Studio</span></div>
      <button type="button" class="btn btn-outline nav-close" data-action="close-nav" aria-label="Đóng menu">✕</button></div>
      <nav class="nav-scroll">
        <p class="nav-title">Tổng quan</p>${off("Dashboard", "WP04-D")}
        <p class="nav-title">Danh mục &amp; Từ điển</p>${off("Danh mục món ăn", "WP04-D")}${off("Nguyên liệu chuẩn", "WP04-D")}
        <p class="nav-title">Quản lý nội dung</p>
        ${item("#/admin/recipes", "Công thức", route.area === "recipes")}
        ${item("#/admin/recipes/review", "Hàng đợi duyệt", route.area === "review")}
        ${item("#/admin/users", "Người dùng", route.area === "users")}
        <p class="nav-title">Nhập dữ liệu</p>${off("Nhập Excel/ZIP", "WP04-F")}
      </nav>
      <div class="nav-foot"><strong>${esc(u.fullName)}</strong><br><span class="muted">${esc(u.email)}</span><br>${roleBadges(u)}</div>`;
    $("#role-badge").innerHTML = forbidden ? badge("danger", "ROLE_USER • 403") : badge("sage", "RBAC: ROLE_ADMIN");
  }
  let navOpen = false;
  function setNav(open) {
    if (navOpen === open) return;
    navOpen = open;
    $("#sidebar").classList.toggle("open", open);
    $("#nav-backdrop").hidden = !open;
    document.body.classList.toggle("locked", open);
    $(".main").inert = open;
    const btn = $('[data-action="open-nav"]');
    btn.setAttribute("aria-expanded", String(open));
    if (open) setTimeout(() => $("#sidebar .nav-close").focus(), 30);
    else btn.focus();
  }

  /* ---------- State screens ---------- */
  const stateCard = (title, text, actions = "", role = "") => `<div class="card state" ${role ? `role="${role}"` : ""}><h2>${title}</h2><p>${text}</p><div class="actions">${actions}</div></div>`;
  const retry = '<button type="button" class="btn btn-outline" data-action="retry">Thử lại</button>';
  function stateScreen(route) {
    const users = route.area === "users";
    switch (state.view) {
      case "loading": return `<div class="card"><div class="card-body" aria-busy="true" aria-label="Đang tải dữ liệu">${'<div class="skel"></div>'.repeat(6)}</div></div>`;
      case "api-error": return stateCard("Máy chủ gặp lỗi", "Không tải được dữ liệu. <code>500 INTERNAL_SERVER_ERROR</code>", retry, "alert");
      case "network": return stateCard("Không kết nối được máy chủ", "Kiểm tra kết nối mạng rồi thử lại. <code>NETWORK_ERROR</code>", retry, "alert");
      case "forbidden": return stateCard("Bạn không có quyền truy cập", "Tài khoản hiện tại chỉ có quyền thành viên. Backend từ chối mọi API <code>/api/v1/admin/**</code> (<code>403 FORBIDDEN</code>).", '<button type="button" class="btn btn-primary" data-action="fake" data-msg="Sẽ điều hướng về trang chủ Cookly">Quay lại Cookly</button><button type="button" class="btn btn-outline" data-action="fake" data-msg="Sẽ mở trang hồ sơ">Xem hồ sơ</button>', "alert");
      case "revoked": return stateCard("Phiên đăng nhập đã kết thúc", "Quyền của tài khoản đã thay đổi nên token hiện tại không còn hiệu lực (<code>401 INVALID_ACCESS_TOKEN</code>). Nếu refresh token cũng bị thu hồi, bạn cần đăng nhập lại.", '<button type="button" class="btn btn-primary" data-action="relogin">Đăng nhập lại</button>', "alert");
      case "not-found": return users
        ? stateCard("Không tìm thấy người dùng", "Tài khoản không tồn tại hoặc đã bị xóa. <code>404 USER_NOT_FOUND</code>", '<a class="btn btn-outline" href="#/admin/users" data-action="retry-link">Về danh sách</a>', "alert")
        : stateCard("Công thức không còn tồn tại", "Công thức đã bị xóa mềm hoặc không tồn tại. <code>404 RESOURCE_NOT_FOUND</code>", '<a class="btn btn-outline" href="#/admin/recipes" data-action="retry-link">Về danh sách</a>', "alert");
      case "empty":
        if (route.area === "review") return stateCard("Không có công thức chờ duyệt", "Hàng đợi đã được xử lý hết.", '<a class="btn btn-outline" href="#/admin/recipes" data-action="retry-link">Xem tất cả công thức</a>');
        if (users) return stateCard("Chưa có người dùng", "Danh sách người dùng đang trống.", retry);
        return stateCard("Chưa có công thức", "Tạo bản nháp biên tập đầu tiên.", '<a class="btn btn-primary" href="#/admin/recipes/new" data-action="retry-link">+ Tạo công thức</a>');
      default: return "";
    }
  }

  /* ---------- Shared list pieces ---------- */
  function paginate(list, f) {
    const totalPages = Math.max(1, Math.ceil(list.length / f.size));
    f.page = Math.min(f.page, totalPages - 1);
    return { rows: list.slice(f.page * f.size, (f.page + 1) * f.size), meta: { page: f.page, size: f.size, totalElements: list.length, totalPages } };
  }
  const pager = (scope, m, unit) => `<div class="pager"><span class="num">Trang ${m.page + 1} / ${m.totalPages} • Tổng ${m.totalElements} ${unit}</span>
    <span class="actions"><label class="sr-only" for="size-${scope}">Số dòng mỗi trang</label>
    <select id="size-${scope}" class="input" data-filter="${scope}" data-key="size">${[5, 10, 20, 50].map((s) => `<option value="${s}" ${s === m.size ? "selected" : ""}>${s} / trang</option>`).join("")}</select>
    <button type="button" class="btn btn-outline" data-action="page" data-scope="${scope}" data-to="${m.page - 1}" ${m.page === 0 ? "disabled" : ""}>← Trước</button>
    <button type="button" class="btn btn-outline" data-action="page" data-scope="${scope}" data-to="${m.page + 1}" ${m.page >= m.totalPages - 1 ? "disabled" : ""}>Sau →</button></span></div>`;
  const filterToggle = (scope) => `<button type="button" class="btn btn-outline filter-toggle" id="toggle-${scope}" data-action="toggle-filters" data-scope="${scope}" aria-expanded="${!!state.open[scope]}">${state.open[scope] ? "Ẩn bộ lọc" : "Bộ lọc & sắp xếp"}</button>`;
  const opts = (pairs, value) => pairs.map(([v, l]) => `<option value="${esc(v)}" ${v === value ? "selected" : ""}>${esc(l)}</option>`).join("");
  const field = (scope, key, label, control) => `<label class="field">${label}${control}</label>`;
  const sel = (scope, key, label, pairs, value) => field(scope, key, label, `<select class="input" id="f-${scope}-${key}" data-filter="${scope}" data-key="${key}">${opts(pairs, value)}</select>`);
  const txt = (scope, key, label, value, ph, type = "text") => field(scope, key, label, `<input class="input" id="f-${scope}-${key}" type="${type}" min="0" data-filter="${scope}" data-key="${key}" value="${esc(value)}" placeholder="${esc(ph)}">`);

  /* ---------- Recipe list ---------- */
  function searchRecipes() {
    const f = state.rf;
    const q = f.q.trim().toLowerCase();
    const list = F.recipes.filter((r) =>
      (f.includeDeleted || !r._deleted) && (!f.status || r.status === f.status) && (!f.sourceType || r.sourceType === f.sourceType) &&
      (!f.category || r.category.slug === f.category) && (!f.difficulty || r.difficulty === f.difficulty) && (!f.authorId || r.author.id === f.authorId) &&
      (f.maxCookTime === "" || r.cookTimeMinutes <= +f.maxCookTime) && (f.maxCalories === "" || (r.nutrition && r.nutrition.calories <= +f.maxCalories)) &&
      (!f.tag || r.tags.some((t) => [t.name.toLowerCase(), t.slug].includes(f.tag.trim().toLowerCase()))) &&
      (!q || [r.title, r.summary, r.recipeCode, r.slug, ...r.ingredients.map((i) => i.ingredientName)].some((s) => String(s).toLowerCase().includes(q))));
    const [key, dir] = f.sort.split(",");
    return list.sort((a, b) => String(a[key]).localeCompare(String(b[key]), "vi", { numeric: true }) * (dir === "desc" ? -1 : 1));
  }
  const menuBtn = (r) => `<button type="button" class="btn btn-outline" data-action="recipe-menu" data-id="${r.id}" aria-haspopup="menu" aria-expanded="false" aria-label="Thao tác khác cho ${esc(r.title)}">⋯</button>`;
  const rowActions = (r) => `<div class="actions">${r._deleted ? `<button type="button" class="btn btn-outline" data-action="restore" data-id="${r.id}">Khôi phục</button>` : `<a class="btn btn-outline" href="#/admin/recipes/${r.id}" aria-label="Xem ${esc(r.title)}">Xem</a>`}${menuBtn(r)}</div>`;
  const titleCell = (r) => (r._deleted ? `<strong>${esc(r.title)}</strong>` : `<a class="title-link" href="#/admin/recipes/${r.id}">${esc(r.title)}</a>`) + `<br><span class="muted num">${esc(r.recipeCode)}</span>`;
  function recipeResults() {
    const list = searchRecipes();
    if (!list.length) return `<div class="state"><h2>Không có kết quả</h2><p>Không công thức nào khớp bộ lọc hiện tại.</p><button type="button" class="btn btn-outline" data-action="reset" data-scope="r">Xóa bộ lọc</button></div>`;
    const { rows, meta } = paginate(list, state.rf);
    return `<div class="table-wrap"><table aria-label="Danh sách công thức">
      <colgroup><col style="width:27%"><col style="width:11%"><col style="width:13%"><col style="width:9%"><col style="width:14%"><col style="width:11%"><col style="width:15%"></colgroup>
      <thead><tr><th>Công thức</th><th>Danh mục</th><th>Tác giả</th><th>Nguồn</th><th>Trạng thái</th><th>Cập nhật</th><th>Thao tác</th></tr></thead>
      <tbody>${rows.map((r) => `<tr><td><div class="item-top">${thumb(r)}<div>${titleCell(r)}</div></div></td><td>${esc(r.category.name)}</td><td>${person(r.author)}</td><td>${SOURCE[r.sourceType]}</td><td>${sBadge(r)}</td><td class="num">${fmt(r.updatedAt)}</td><td>${rowActions(r)}</td></tr>`).join("")}</tbody></table></div>
      <div class="cards">${rows.map((r) => `<article class="item"><div class="item-top">${thumb(r)}<div>${titleCell(r)}</div></div><div>${sBadge(r)}</div>
        <p class="muted">${esc(r.category.name)} • ${person(r.author)} • ${SOURCE[r.sourceType]}<br>Cập nhật ${fmt(r.updatedAt)}</p>${rowActions(r)}</article>`).join("")}</div>
      ${pager("r", meta, "công thức")}`;
  }
  function recipeList() {
    const f = state.rf;
    const author = f.authorId && F.brief(f.authorId);
    return `<div class="page-head"><div><p class="eyebrow">Nội dung</p><h1>Quản lý công thức</h1><p class="muted">Biên tập, kiểm duyệt và lưu trữ công thức. Tổng số lấy từ <code>meta.totalElements</code>.</p></div>
      <div class="actions"><a class="btn btn-outline" href="#/admin/recipes/review">Hàng đợi duyệt (${F.recipes.filter((r) => !r._deleted && r.status === "PENDING_REVIEW").length})</a><a class="btn btn-primary" href="#/admin/recipes/new">+ Tạo công thức</a></div></div>
      <div class="card"><form role="search" class="${state.open.r ? "show-filters" : ""}" data-noop><div class="filters">
        ${txt("r", "q", "Tìm kiếm", f.q, "Tên, mã, slug, nguyên liệu", "search")}
        ${sel("r", "status", "Trạng thái", [["", "Tất cả"], ...Object.entries(STATUS).map(([k, v]) => [k, v[1]])], f.status)}
        ${sel("r", "sourceType", "Nguồn", [["", "Tất cả"], ...Object.entries(SOURCE)], f.sourceType)}
        ${sel("r", "category", "Danh mục", [["", "Tất cả"], ...F.categories.map((c) => [c.slug, c.name])], f.category)}
        ${sel("r", "sort", "Sắp xếp", [["createdAt,desc", "Mới tạo nhất"], ["updatedAt,desc", "Mới cập nhật"], ["title,asc", "Tên A → Z"], ["recipeCode,asc", "Mã A → Z"]], f.sort)}
      </div>
      <details class="more" ${f.difficulty || f.maxCookTime || f.maxCalories || f.tag ? "open" : ""}><summary>Bộ lọc nâng cao</summary><div class="filters">
        ${sel("r", "difficulty", "Độ khó", [["", "Tất cả"], ...Object.entries(LEVEL)], f.difficulty)}
        ${txt("r", "maxCookTime", "Thời gian nấu tối đa (phút)", f.maxCookTime, "vd 45", "number")}
        ${txt("r", "maxCalories", "Calo tối đa / khẩu phần", f.maxCalories, "vd 500", "number")}
        ${txt("r", "tag", "Tag (khớp chính xác tên/slug)", f.tag, "vd gia-dinh")}
      </div></details>
      <div class="filter-foot"><label class="check"><input type="checkbox" id="f-r-includeDeleted" data-filter="r" data-key="includeDeleted" ${f.includeDeleted ? "checked" : ""}> Hiện cả công thức đã xóa mềm</label>
      ${author ? `<button type="button" class="btn btn-outline" data-action="clear-author">Tác giả: ${esc(author.fullName)} ✕</button>` : ""}
      <button type="button" class="btn btn-ghost" data-action="reset" data-scope="r">Đặt lại bộ lọc</button></div>${filterToggle("r")}</form></div>
      <div class="card" id="results">${recipeResults()}</div>`;
  }

  /* ---------- Queue ---------- */
  function queue() {
    const list = F.recipes.filter((r) => !r._deleted && r.status === "PENDING_REVIEW").sort((a, b) => a.createdAt.localeCompare(b.createdAt));
    if (!list.length) { state.view = "empty"; const h = stateScreen({ area: "review" }); state.view = "ready"; return queueHead(0) + h; }
    const { rows, meta } = paginate(list, state.qf);
    const link = (r) => `<a class="btn btn-primary" href="#/admin/recipes/review/${r.id}" aria-label="Xem và duyệt ${esc(r.title)}">Xem &amp; duyệt</a>`;
    return queueHead(list.length) + `<div class="card"><div class="table-wrap"><table aria-label="Hàng đợi chờ duyệt">
      <colgroup><col style="width:34%"><col style="width:13%"><col style="width:15%"><col style="width:11%"><col style="width:13%"><col style="width:14%"></colgroup>
      <thead><tr><th>Công thức</th><th>Danh mục</th><th>Tác giả</th><th>Nguồn</th><th>Ngày tạo</th><th>Thao tác</th></tr></thead>
      <tbody>${rows.map((r) => `<tr><td><div class="item-top">${thumb(r)}<div>${titleCell(r)}<br>${sBadge(r)}</div></div></td><td>${esc(r.category.name)}</td><td>${person(r.author)}</td><td>${SOURCE[r.sourceType]}</td><td class="num">${fmt(r.createdAt)}</td><td>${link(r)}</td></tr>`).join("")}</tbody></table></div>
      <div class="cards">${rows.map((r) => `<article class="item"><div class="item-top">${thumb(r)}<div>${titleCell(r)}</div></div><div>${sBadge(r)}</div><p class="muted">${person(r.author)} • ${SOURCE[r.sourceType]}<br>Ngày tạo ${fmt(r.createdAt)}</p>${link(r)}</article>`).join("")}</div>
      ${pager("q", meta, "công thức chờ duyệt")}</div>`;
  }
  const queueHead = (n) => `<div class="page-head"><div><p class="eyebrow">Kiểm duyệt</p><h1>Hàng đợi chờ duyệt <span class="num">(${n})</span></h1>
    <p class="muted">Sắp theo ngày tạo, cũ nhất trước. API danh sách không trả thời điểm gửi duyệt.</p></div><div class="actions"><a class="btn btn-outline" href="#/admin/recipes">Tất cả công thức</a></div></div>`;

  /* ---------- Detail ---------- */
  const facts = (pairs) => `<dl class="facts">${pairs.map(([k, v]) => `<div><dt>${k}</dt><dd>${v}</dd></div>`).join("")}</dl>`;
  const section = (title, html) => `<section class="card"><div class="card-body"><h2>${title}</h2>${html}</div></section>`;
  function recipeContent(r) {
    const groups = [...new Set(r.ingredients.map((i) => i.groupName || "Khác"))];
    const n = r.nutrition;
    return [
      section("Tổng quan", `${cover(r) ? `<img class="cover" src="${cover(r)}" alt="${esc(r.images[0].altText)}">` : '<p class="alert info">Chưa có ảnh.</p>'}
        <p>${esc(r.summary)}</p><p class="muted">${esc(r.description)}</p>
        ${facts([["Danh mục", esc(r.category.name)], ["Độ khó", LEVEL[r.difficulty]], ["Sơ chế", r.prepTimeMinutes + " phút"], ["Nấu", r.cookTimeMinutes + " phút"], ["Tổng", r.totalTimeMinutes + " phút"], ["Khẩu phần", r.servings], ["Slug", `<code>${esc(r.slug)}</code>`], ["Tag", r.tags.map((t) => esc(t.name)).join(", ") || "—"]])}`),
      section(`Nguyên liệu (${r.ingredients.length})`, r.ingredients.length ? groups.map((g) => `<h3>${esc(g)}</h3><ul class="ing">${r.ingredients.filter((i) => (i.groupName || "Khác") === g).map((i) => `<li><span>${esc(i.ingredientName)}${i.optional ? " <em>(tùy chọn)</em>" : ""}${i.preparationNote ? ` <span class="muted">— ${esc(i.preparationNote)}</span>` : ""}${i.ingredientId ? "" : ' <span class="badge plain">Nhập tự do</span>'}</span><strong class="num">${i.quantity ?? ""} ${esc(i.unit)}</strong></li>`).join("")}</ul>`).join("") : '<p class="muted">Chưa có nguyên liệu.</p>'),
      section(`Các bước nấu (${r.cookingSteps.length})`, r.cookingSteps.length ? `<ol class="steps">${r.cookingSteps.map((s) => `<li><strong>${esc(s.title || "Bước " + s.stepNumber)}</strong>${s.durationSeconds ? ` <span class="muted num">${Math.round(s.durationSeconds / 60)} phút</span>` : ""}<br>${esc(s.instruction)}${s.tip ? `<br><span class="muted">Mẹo: ${esc(s.tip)}</span>` : ""}</li>`).join("")}</ol>` : '<p class="muted">Chưa có bước nấu.</p>'),
      section("Dinh dưỡng / khẩu phần", n ? facts([["Calo", n.calories ?? "—"], ["Đạm (g)", n.proteinG ?? "—"], ["Carb (g)", n.carbsG ?? "—"], ["Béo (g)", n.fatG ?? "—"], ["Xơ (g)", n.fiberG ?? "—"], ["Đường (g)", n.sugarG ?? "—"], ["Natri (mg)", n.sodiumMg ?? "—"], ["Đơn vị", esc(n.servingUnit || "—")]]) : '<p class="muted">Chưa khai báo.</p>'),
      section(`Hình ảnh (${r.images.length})`, r.images.length ? `<div class="gallery">${r.images.map((i) => `<figure><img src="${i.imageUrl}" alt="${esc(i.altText)}"><figcaption class="muted">${i.imageType}${i.stepNumber ? " • bước " + i.stepNumber : ""}${i.primary ? " • ảnh chính" : ""}</figcaption></figure>`).join("")}</div>` : '<p class="muted">Chưa có ảnh.</p>'),
    ].join("");
  }
  const sideInfo = (r) => section("Trạng thái", `<div>${sBadge(r)}</div>${facts([["Version", r.version], ["Tạo lúc", fmt(r.createdAt)], ["Cập nhật", fmt(r.updatedAt)], ["Xuất bản", fmt(r.publishedAt)], ["Lưu trữ", fmt(r.archivedAt)]])}${r.rejectionReason ? `<div class="alert danger"><strong>Lý do từ chối:</strong> ${esc(r.rejectionReason)}</div>` : ""}`) +
    section("Nguồn gốc", facts([["Nguồn", SOURCE[r.sourceType]], ["Tác giả", person(r.author)], ["Người duyệt", person(r.reviewedBy)], ["Duyệt lúc", fmt(r.reviewedAt)]]) + `<button type="button" class="btn btn-outline" data-action="by-author" data-id="${r.author.id}">Công thức cùng tác giả</button>`);
  const incomplete = (r) => !r.ingredients.length || !r.cookingSteps.length;
  function moderationButtons(r) {
    const b = (action, label, cls, extra = "") => `<button type="button" class="btn ${cls}" data-action="${action}" data-id="${r.id}" ${extra}>${label}</button>`;
    const out = [];
    if (r.status === "PENDING_REVIEW") out.push(b("reject", "Từ chối", "btn-danger-outline"));
    if (r.status === "DRAFT" || r.status === "PENDING_REVIEW") out.push(b("publish", "Xuất bản", "btn-primary", incomplete(r) ? 'disabled aria-describedby="incomplete-note"' : ""));
    if (r.status === "PUBLISHED") out.push(b("archive", "Lưu trữ", "btn-outline"));
    if (r.status === "ARCHIVED") out.push(b("unarchive", "Bỏ lưu trữ về nháp", "btn-outline"));
    return out.join("");
  }
  const incompleteNote = (r) => (incomplete(r) && ["DRAFT", "PENDING_REVIEW"].includes(r.status) ? '<p class="alert" id="incomplete-note">Chưa thể xuất bản: cần ít nhất 1 nguyên liệu và 1 bước nấu (<code>422 RECIPE_INCOMPLETE</code>).</p>' : "");
  function detail(r) {
    const logs = F.logs[r.id] || [];
    return `<div class="page-head"><div><p class="eyebrow num">${esc(r.recipeCode)} • v${r.version}</p><h1>${esc(r.title)}</h1><div>${sBadge(r)}</div></div>
      <div class="actions"><a class="btn btn-outline" href="#/admin/recipes/${r.id}/edit">Sửa</a>${moderationButtons(r)}${menuBtn(r)}</div></div>
      ${reloadNotice(r)}${incompleteNote(r)}
      <div class="detail"><div class="stack">${recipeContent(r)}</div><div class="stack">${sideInfo(r)}
      ${section("Lịch sử gần đây", timeline(logs.slice(0, 3)) + `<a class="btn btn-outline" href="#/admin/recipes/${r.id}/history">Xem toàn bộ (${logs.length})</a>`)}</div></div>`;
  }
  const FUTURE_CONTRACT_LABEL = "PROPOSED FUTURE BACKEND CONTRACT — NOT CURRENTLY IMPLEMENTED";
  const E1A_FUTURE_NOTE = "Ghi chú WP04-E1A (chưa tồn tại ở Backend hiện tại): GET Recipe Detail cần trả strong ETag thực từ server tương ứng với phiên bản Recipe (trình duyệt đọc được qua CORS exposed header ETag, không tự dựng từ version); Publish/Reject gửi lại đúng ETag đó trong header If-Match; Backend kiểm tra precondition, trạng thái và mutation trong cùng transaction (thiếu header: 428; không khớp: 412; không ghi Moderation Log khi conflict).";
  const contractNotice = (lead = "") => `<div class="alert contract" role="note"><strong class="contract-tag">${FUTURE_CONTRACT_LABEL}</strong><p class="muted">${lead ? lead + " " : ""}${E1A_FUTURE_NOTE}</p></div>`;
  function review(r) {
    const pending = r.status === "PENDING_REVIEW";
    if (!Object.prototype.hasOwnProperty.call(state.fetchedEtags, r.id)) state.fetchedEtags[r.id] = r._etag;
    const serverEtag = state.fetchedEtags[r.id];
    return `<div class="page-head"><div><p class="eyebrow">Đang duyệt • <span class="num">${esc(r.recipeCode)} • v${r.version}</span></p><h1>${esc(r.title)}</h1><div>${sBadge(r)}</div></div>
      <div class="actions"><a class="btn btn-outline" href="#/admin/recipes/review">← Hàng đợi</a><a class="btn btn-outline" href="#/admin/recipes/${r.id}/history">Lịch sử</a></div></div>
      ${pending ? "" : '<p class="alert">Công thức này không còn ở trạng thái chờ duyệt. Có thể một Admin khác đã xử lý.</p>'}
      ${reloadNotice(r)}${incompleteNote(r)}
      <div class="detail"><div class="stack">${recipeContent(r)}</div><div class="stack">${sideInfo(r)}${contractNotice()}</div></div>
      ${pending ? `<div class="action-bar"><p class="muted">Quyết định áp dụng cho phiên bản <strong class="num">v${r.version}</strong> · <code>ETag (từ GET): ${esc(serverEtag || "Chưa đọc được")}</code></p><div class="actions">${moderationButtons(r)}</div></div>` : ""}`;
  }
  const timeline = (logs) => `<ul class="timeline">${logs.map((l) => `<li><strong>${ACTION[l.action]}</strong> • ${person(l.actor)}<br><span class="muted num">${fmt(l.createdAt)}</span><br>${l.fromStatus ? STATUS[l.fromStatus][1] : "—"} → ${STATUS[l.toStatus][1]}${l.reason ? `<br>Lý do: ${esc(l.reason)}` : ""}</li>`).join("")}</ul>`;
  const history = (r) => {
    const logs = F.logs[r.id] || [];
    const { rows, meta } = paginate(logs, state.hf);
    return `<div class="page-head"><div><p class="eyebrow num">${esc(r.recipeCode)}</p><h1>Lịch sử kiểm duyệt</h1><p class="muted">${esc(r.title)}. Chỉ đọc, không sửa hoặc xóa được; mới nhất trước.</p></div>
      <div class="actions"><a class="btn btn-outline" href="${r._deleted ? "#/admin/recipes" : "#/admin/recipes/" + r.id}">← Quay lại</a></div></div>
      ${section(logs.length + " bản ghi", logs.length ? timeline(rows) + pager("h", meta, "bản ghi") : '<p class="muted">Chưa có bản ghi.</p>')}`;
  };

  /* ---------- Moderation & lifecycle actions ---------- */
  const takeSubmit = () => { const s = state.submit; state.submit = "ok"; $("#sc-submit").value = "ok"; return s; };
  const errorBody = (code, text) => `<div class="alert danger" role="alert">${text}<br><code>${code}</code></div>`;
  function genericFailure(outcome) {
    if (outcome === "api-error") dialog({ title: "Thao tác chưa thực hiện được", alert: true, body: errorBody("500 INTERNAL_SERVER_ERROR", "Máy chủ gặp lỗi. Hãy tải lại để kiểm tra trạng thái trước khi thử lại."), cancel: "Đóng" });
    else if (outcome === "network") dialog({ title: "Mất kết nối", alert: true, body: errorBody("NETWORK_ERROR", "Không rõ máy chủ đã nhận yêu cầu hay chưa. Hãy tải lại dữ liệu trước khi thao tác tiếp."), cancel: "Đóng" });
    else return false;
    return true;
  }
  function bump(r) { r.version += 1; r._etag = F.nextEtag(r); r.updatedAt = new Date().toISOString(); }
  function addLog(r, action, from, reason = null, actorId = F.currentUserId) {
    (F.logs[r.id] = F.logs[r.id] || []).unshift({ id: "l-" + Date.now(), recipeId: r.id, actor: F.brief(actorId), action, fromStatus: from, toStatus: r.status, reason, createdAt: new Date().toISOString() });
  }
  const summaryBox = (r, etagText) => facts([["Mã", esc(r.recipeCode)], ["Version", r.version], ...(etagText !== undefined ? [["ETag (header GET)", etagText ? `<code>${esc(etagText)}</code>` : "Chưa có"]] : []), ["Trạng thái", STATUS[r.status][1]], ["Nguyên liệu", r.ingredients.length], ["Bước nấu", r.cookingSteps.length]]);
  const SPEC = {
    publish: { title: "Xuất bản công thức?", confirm: "Xác nhận xuất bản", note: "Công thức sẽ hiển thị công khai ngay.", to: "PUBLISHED", log: "PUBLISH", done: "Đã xuất bản" },
    reject: { title: "Từ chối công thức", confirm: "Xác nhận từ chối", tone: "danger", note: "", to: "REJECTED", log: "REJECT", done: "Đã từ chối" },
    archive: { title: "Lưu trữ công thức?", confirm: "Lưu trữ", note: "Công thức sẽ không còn hiển thị công khai.", to: "ARCHIVED", log: "ARCHIVE", done: "Đã lưu trữ" },
    unarchive: { title: "Bỏ lưu trữ?", confirm: "Đưa về bản nháp", note: "Công thức về trạng thái Bản nháp và không tự xuất bản lại.", to: "DRAFT", log: "UNARCHIVE", done: "Đã đưa về bản nháp" },
    restore: { title: "Khôi phục công thức?", confirm: "Khôi phục", note: "Công thức được khôi phục về Bản nháp. Backend từ chối nếu slug đã bị dùng, hoặc danh mục/nguyên liệu liên kết đã bị xóa.", to: "DRAFT", log: "RESTORE", done: "Đã khôi phục" },
    delete: { title: "Xóa mềm công thức?", confirm: "Xóa mềm", tone: "danger", note: "Công thức bị ẩn và slug được giải phóng. Có thể khôi phục về Bản nháp từ danh sách (bật “Hiện cả công thức đã xóa mềm”).", log: "SOFT_DELETE", done: "Đã xóa mềm" },
  };
  const guarded = (kind) => kind === "publish" || kind === "reject";
  const PROPOSED = (wp) => `<p class="alert info"><strong>Contract đề xuất ${wp} — Backend hiện chưa hỗ trợ.</strong></p>`;
  function otherAdminEdits(r) {
    bump(r);
    r.summary += " (Vừa được cập nhật bởi người khác.)";
    addLog(r, "EDIT", r.status, null, "u-2");
  }
  function reloadForReview(r) {
    closeDialog(false);
    state.fetchedEtags[r.id] = r._etag;
    state.reloaded = r.id;
    render(true);
    $("#view").focus({ preventScroll: true });
    $("#announce").textContent = `Đã tải lại bản mới nhất v${r.version} kèm ETag thực từ máy chủ (${r._etag}). Hãy rà soát nội dung rồi xác nhận lại quyết định.`;
  }
  const reloadNotice = (r) => (state.reloaded === r.id ? `<p class="alert" role="status" id="reload-notice">Đã tải trạng thái mới nhất: <strong>v${r.version}</strong> · <code>ETag (máy chủ): ${esc(state.fetchedEtags[r.id] || r._etag)}</code>. Chưa có quyết định nào được áp dụng; hãy rà soát nội dung và xác nhận lại thao tác.${state.reasons[r.id] ? " <em>Lý do từ chối bạn đã nhập vẫn được giữ lại.</em>" : ""}</p>` : "");
  function lifecycle(kind, id, from) {
    const r = F.recipes.find((x) => x.id === id);
    const s = SPEC[kind];
    const seenVersion = r.version;
    const seenEtag = guarded(kind) ? (state.fetchedEtags[r.id] ?? r._etag) : null;
    const reason = kind === "reject" ? `<label class="field">Lý do từ chối (bắt buộc)<textarea class="input" id="reason" rows="4" aria-required="true" aria-describedby="reason-hint reason-err">${esc(state.reasons[id] || "")}</textarea>
      <span class="hint num" id="reason-hint">${(state.reasons[id] || "").length} / 2000 ký tự. Tác giả sẽ đọc được.</span><span class="err" id="reason-err" aria-live="polite"></span></label>` : "";
    const el = dialog({
      title: s.title, confirm: s.confirm, tone: s.tone || "primary", alert: s.tone === "danger", from,
      body: `<p><strong>${esc(r.title)}</strong></p>${summaryBox(r, guarded(kind) ? seenEtag : undefined)}${guarded(kind) ? `<p class="alert" id="guard-note">Mô phỏng gửi header <code>If-Match: ${esc(seenEtag)}</code> (lấy nguyên văn từ <code>ETag</code> của <code>GET</code> chi tiết, <strong>không tự dựng từ version</strong>). Backend hiện tại <strong>chưa xử lý</strong> <code>If-Match</code>; đây là mô phỏng <strong>FUTURE BACKEND CONTRACT</strong>.</p>${contractNotice()}` : ""}${s.note ? `<p class="muted">${s.note}</p>` : ""}${reason}`,
      onConfirm: (box, button) => {
        let text = null;
        if (kind === "reject") {
          const t = $("#reason", box);
          text = t.value.trim();
          state.reasons[r.id] = t.value;
          const problem = !text ? "Vui lòng nhập lý do từ chối." : text.length > 2000 ? "Lý do tối đa 2000 ký tự." : /<[^>]*>|javascript:/i.test(text) ? "Không được chứa HTML hoặc script." : "";
          t.setAttribute("aria-invalid", String(!!problem));
          $("#reason-err", box).textContent = problem;
          if (problem) return t.focus();
        }
        button.disabled = true;
        button.textContent = "Đang xử lý…";
        setTimeout(() => finish(kind, r, seenVersion, seenEtag, text), 250);
      },
    });
    const t = $("#reason", el);
    if (t) t.addEventListener("input", () => { $("#reason-hint", el).textContent = `${t.value.length} / 2000 ký tự. Tác giả sẽ đọc được.`; });
  }
  function finish(kind, r, seenVersion, seenEtag, text) {
    const outcome = takeSubmit();
    const s = SPEC[kind];
    if (genericFailure(outcome)) return;
    const keepReason = kind === "reject" && text ? "<br><strong>Lý do từ chối bạn đã nhập vẫn được giữ lại.</strong>" : "";
    if (outcome === "version" && guarded(kind)) {
      otherAdminEdits(r);
      return dialog({ title: "Công thức đã thay đổi", alert: true, confirm: "Tải phiên bản mới",
        body: `<div class="alert danger" role="alert">Bạn đang xem <strong>v${seenVersion}</strong>, bản mới nhất là <strong>v${r.version}</strong>. Chưa có thao tác nào được gửi.${keepReason}</div>
          <p class="muted">Phát hiện bởi bước tải lại phía giao diện (best-effort). Thay đổi xảy ra sau bước này sẽ không bị phát hiện với Backend hiện tại.</p>${contractNotice()}`,
        onCancel: () => reloadForReview(r), onConfirm: () => reloadForReview(r) });
    }
    if ((outcome === "missing-precondition" || (guarded(kind) && !seenEtag)) && guarded(kind)) {
      return dialog({ title: "Thiếu điều kiện tiên quyết (If-Match)", alert: true, confirm: "Tải lại bản mới và ETag từ máy chủ", cancel: "",
        body: errorBody("428 PRECONDITION_REQUIRED", `Chưa nhận hoặc chưa gửi kèm header <code>If-Match</code> thực tế từ phản hồi <code>GET</code> (hệ thống <strong>không tự dựng ETag từ trường version</strong> và cần CORS exposed header <code>ETag</code>). Không tự gửi lại Publish/Reject; trạng thái không đổi và không ghi Moderation Log.${keepReason}`) + contractNotice(),
        onCancel: () => reloadForReview(r), onConfirm: () => reloadForReview(r) });
    }
    if (outcome === "conflict" && guarded(kind)) {
      otherAdminEdits(r);
      return dialog({ title: "Nội dung công thức đã thay đổi", alert: true, confirm: "Tải lại và rà soát bản mới", cancel: "",
        body: errorBody("412 PRECONDITION_FAILED", `Bạn đã gửi <code>If-Match: ${esc(seenEtag)}</code>, nhưng <code>ETag</code> thực tế trên máy chủ hiện là <code>${esc(r._etag)}</code> (<code>v${r.version}</code>). Nội dung công thức đã thay đổi: không tự Publish/Reject lại, không tự ghi đè, trạng thái giữ nguyên và không ghi Moderation Log. Cần tải lại bản mới, lấy ETag mới và xác nhận lại.${keepReason}`) + contractNotice(),
        onCancel: () => reloadForReview(r), onConfirm: () => reloadForReview(r) });
    }
    if (outcome === "state") {
      const before = r.status;
      r.status = r.status === "PENDING_REVIEW" ? "PUBLISHED" : r.status === "PUBLISHED" ? "ARCHIVED" : "PENDING_REVIEW";
      bump(r);
      addLog(r, r.status === "PUBLISHED" ? "PUBLISH" : r.status === "ARCHIVED" ? "ARCHIVE" : "SUBMIT_REVIEW", before);
      return dialog({ title: "Công thức đã được xử lý", alert: true, confirm: "Tải trạng thái mới",
        body: errorBody("422 INVALID_RECIPE_STATE_TRANSITION", `Trạng thái hiện tại là “${STATUS[r.status][1]}” nên thao tác không còn hợp lệ.${keepReason}`),
        onConfirm: () => { closeDialog(false); state.fetchedEtags[r.id] = r._etag; render(true); $("#view").focus({ preventScroll: true }); } });
    }
    const before = r.status;
    if (kind === "delete") r._deleted = true;
    else {
      if (kind === "restore") r._deleted = false;
      r.status = s.to;
      const now = new Date().toISOString();
      r.publishedAt = s.to === "PUBLISHED" ? now : null;
      r.archivedAt = s.to === "ARCHIVED" ? now : null;
      r.rejectionReason = s.to === "REJECTED" ? text : null;
      r.reviewedBy = kind === "restore" ? null : F.brief(F.currentUserId);
      r.reviewedAt = kind === "restore" ? null : now;
    }
    bump(r);
    addLog(r, s.log, before, text);
    delete state.reasons[r.id];
    delete state.fetchedEtags[r.id];
    state.reloaded = "";
    closeDialog(false);
    toast(guarded(kind) ? `${s.done}: ${r.title} (${FUTURE_CONTRACT_LABEL}: đã gửi If-Match ${seenEtag})` : `${s.done}: ${r.title}`);
    if (kind === "delete" && location.hash !== "#/admin/recipes") location.hash = "#/admin/recipes";
    else if ((kind === "publish" || kind === "reject") && location.hash.startsWith("#/admin/recipes/review/")) location.hash = "#/admin/recipes/review";
    else render(true);
    $("#view").focus({ preventScroll: true });
  }

  /* ---------- Editor ---------- */
  const clone = (v) => JSON.parse(JSON.stringify(v));
  function syncStepAndImageLinks(d) {
    const stepKeyToNum = new Map();
    d.cookingSteps.forEach((c, idx) => {
      c.stepNumber = idx + 1;
      stepKeyToNum.set(c.clientKey, idx + 1);
    });
    d.images.forEach((m, idx) => {
      m.sortOrder = idx;
      if (m.imageType === "STEP") {
        const mapped = stepKeyToNum.get(m.stepClientKey);
        m.stepNumber = mapped ?? null;
      } else {
        m.stepClientKey = "";
        m.stepNumber = null;
        delete m._orphanedStep;
      }
    });
  }
  function effectiveCoverKey(images) {
    const chosen = images.find((m) => m.primary) || images.find((m) => m.imageType === "COVER") || images[0];
    return chosen ? chosen.clientKey : "";
  }
  function newDraft(r) {
    const d = r ? clone(r) : { id: null, recipeCode: "", title: "", slug: "", summary: "", description: "", category: { id: "" }, difficulty: "", prepTimeMinutes: "", cookTimeMinutes: "", servings: "", ingredients: [], cookingSteps: [], images: [], nutrition: null, tags: [], version: 0, status: "DRAFT" };
    d.categoryId = d.category.id;
    d.tagText = d.tags.map((t) => t.name).join(", ");
    d.ingredients.forEach((g) => { if (!g.clientKey) g.clientKey = nextKey("ing"); });
    d.cookingSteps.sort((a, b) => a.stepNumber - b.stepNumber);
    d.cookingSteps.forEach((c) => { if (!c.clientKey) c.clientKey = nextKey("step"); });
    d.images.sort((a, b) => a.sortOrder - b.sortOrder);
    d.images.forEach((m) => {
      if (!m.clientKey) m.clientKey = nextKey("img");
      if (m.imageType === "STEP") {
        const target = d.cookingSteps.find((c) => c.stepNumber === m.stepNumber);
        m.stepClientKey = target ? target.clientKey : "";
      } else m.stepClientKey = "";
    });
    syncStepAndImageLinks(d);
    return { data: d, dirty: false, errors: {}, conflict: false, serverVersion: null, copied: false, key: r ? r.id : "new" };
  }
  function input(path, label, value, o = {}) {
    const id = "e-" + path.replace(/\./g, "-");
    const err = state.draft.errors[path];
    const desc = [o.hint && id + "-h", err && id + "-x"].filter(Boolean).join(" ");
    const attrs = `id="${id}" class="input" data-path="${path}" ${err ? 'aria-invalid="true"' : ""} ${desc ? `aria-describedby="${desc}"` : ""} ${o.required ? 'aria-required="true"' : ""} ${o.readonly ? "readonly" : ""}`;
    const control = o.options ? `<select ${attrs}>${opts(o.options, value ?? "")}</select>`
      : o.rows ? `<textarea ${attrs} rows="${o.rows}">${esc(value)}</textarea>`
      : `<input ${attrs} type="${o.type || "text"}" value="${esc(value)}">`;
    return `<div class="field ${o.wide ? "wide" : ""}"><label for="${id}">${label}${o.required ? " *" : ""}</label>${control}${o.hint ? `<span class="hint" id="${id}-h">${o.hint}</span>` : ""}${err ? `<span class="err" id="${id}-x">${esc(err)}</span>` : ""}</div>`;
  }
  const moveBtn = (kind, key, i, dir, ariaTitle, disabled) => `<button type="button" class="btn btn-outline" id="mv-${kind}-${key}-${dir}" data-action="move-row" data-kind="${kind}" data-index="${i}" data-dir="${dir}" aria-label="Di chuyển ${esc(ariaTitle)} ${dir === "up" ? "lên vị trí trước" : "xuống vị trí sau"}" ${disabled ? "disabled" : ""}>${dir === "up" ? "↑" : "↓"}</button>`;
  const rowBox = (title, kind, key, i, ariaTitle, body, total, badgeHtml = "") => `<div class="row-box" data-client-key="${esc(key)}"><div class="row-head"><h3>${title}${badgeHtml ? " " + badgeHtml : ""}</h3><div class="actions">${total ? moveBtn(kind, key, i, "up", ariaTitle, i === 0) + moveBtn(kind, key, i, "down", ariaTitle, i === total - 1) : ""}<button type="button" class="btn btn-danger-outline" data-action="remove-row" data-kind="${kind}" data-index="${i}" aria-label="Gỡ ${esc(ariaTitle)}">Gỡ</button></div></div><div class="form-grid">${body}</div></div>`;
  const addBtn = (kind, label) => `<button type="button" class="btn btn-outline" data-action="add-row" data-kind="${kind}">${label}</button>`;
  function editor() {
    const { data: d, errors, conflict, serverVersion, copied, key } = state.draft;
    const isNew = key === "new";
    const count = Object.keys(errors).length;
    const unitsFor = (i) => (F.catalog.find((c) => c.id === i.ingredientId) || {}).allowedUnits;
    const coverKey = effectiveCoverKey(d.images);
    return `<div class="page-head"><div><p class="eyebrow num">${isNew ? "POST /admin/recipes" : esc(d.recipeCode) + " • v" + d.version}</p><h1>${isNew ? "Tạo công thức" : "Sửa công thức"}</h1><p class="muted">${isNew ? "Công thức mới ở trạng thái Bản nháp, nguồn Thủ công." : esc(d.title)}</p><div class="head-badges">${isNew ? badge("", "Bản nháp") : sBadge(d)}<span id="dirty-indicator" class="badge ${state.draft.dirty ? "butter" : "outline"}" role="status" aria-live="polite">${state.draft.dirty ? "● Có thay đổi chưa lưu" : "Chưa có thay đổi"}</span></div></div></div>
      ${d.status === "PUBLISHED" ? '<p class="alert" role="note"><strong>Công thức đang Đã xuất bản (<code>PUBLISHED</code>).</strong> Khi lưu <code>PUT</code>, mọi thay đổi sẽ có hiệu lực công khai ngay lập tức — không có bản nháp tách riêng hay quy trình duyệt lại.</p>' : ""}
      ${conflict ? `<div class="alert danger" role="alert" id="editor-conflict-box"><strong>Xung đột phiên bản cập nhật</strong> (<code>409 RECIPE_VERSION_CONFLICT</code> — cơ chế <code>PUT</code> tách biệt hoàn toàn với <code>412</code> của Moderation).<p>Máy chủ đang ở <strong>v${serverVersion}</strong> (trong khi form đang giữ <strong>v${d.version}</strong>). Toàn bộ dữ liệu bạn đang sửa được giữ nguyên, không tự gửi lại và không bị ghi đè.</p>
        <div class="actions"><button type="button" class="btn btn-outline" data-action="copy-draft-work">Sao chép bản đang sửa (JSON)</button><button type="button" class="btn btn-danger" data-action="confirm-reload-draft">Tải bản mới từ máy chủ (bỏ thay đổi)</button>${copied ? '<span class="badge sage" role="status">Đã sao chép JSON bản đang sửa</span>' : ""}</div>
        <details class="unsaved-details"><summary>Xem / chép thủ công toàn bộ dữ liệu chưa lưu</summary><pre id="unsaved-copy-pre">${payloadText()}</pre></details></div>` : ""}
      ${count ? `<div class="alert danger" role="alert" tabindex="-1" id="error-summary">Có ${count} lỗi cần sửa: ${Object.values(errors).map(esc).join(" · ")}</div>` : ""}
      <form id="recipe-form" class="stack" novalidate>
      ${section("Thông tin công thức", `<div class="form-grid">
        ${input("title", "Tên công thức", d.title, { required: true, wide: true })}
        ${isNew ? input("recipeCode", "Mã công thức", d.recipeCode, { hint: "Để trống để máy chủ tự sinh" }) : input("recipeCode", "Mã công thức", d.recipeCode, { readonly: true, hint: "Không đổi được khi sửa" })}
        ${input("slug", "Slug", d.slug, { hint: "kebab-case, có thể để trống" })}
        ${input("categoryId", "Danh mục", d.categoryId, { required: true, options: [["", "Chọn danh mục"], ...F.categories.map((c) => [c.id, c.name])] })}
        ${input("difficulty", "Độ khó", d.difficulty, { required: true, options: [["", "Chọn độ khó"], ...Object.entries(LEVEL)] })}
        ${input("prepTimeMinutes", "Sơ chế (phút)", d.prepTimeMinutes, { type: "number", required: true })}
        ${input("cookTimeMinutes", "Nấu (phút)", d.cookTimeMinutes, { type: "number", required: true })}
        ${input("servings", "Khẩu phần", d.servings, { type: "number", required: true })}
        ${input("summary", "Tóm tắt (≤500)", d.summary, { rows: 2, wide: true })}
        ${input("description", "Mô tả (≤20000)", d.description, { rows: 4, wide: true })}
        ${input("tagText", "Tag, cách nhau bằng dấu phẩy (≤20)", d.tagText, { wide: true })}</div>`)}
      ${section(`Nguyên liệu (${d.ingredients.length}/100)`, d.ingredients.map((g, i) => rowBox("Nguyên liệu " + (i + 1), "ingredients", g.clientKey, i, "Nguyên liệu " + (i + 1),
        input(`ingredients.${i}.ingredientId`, "Từ điển", g.ingredientId || "", { options: [["", "— Nhập tự do —"], ...F.catalog.map((c) => [c.id, c.name])] }) +
        input(`ingredients.${i}.ingredientName`, "Tên hiển thị", g.ingredientName) +
        input(`ingredients.${i}.groupName`, "Nhóm", g.groupName) +
        input(`ingredients.${i}.quantity`, "Số lượng", g.quantity, { type: "number" }) +
        (unitsFor(g) ? input(`ingredients.${i}.unit`, "Đơn vị", g.unit, { options: [["", "—"], ...unitsFor(g).map((u) => [u, u])] }) : input(`ingredients.${i}.unit`, "Đơn vị", g.unit)) +
        input(`ingredients.${i}.preparationNote`, "Ghi chú sơ chế", g.preparationNote) +
        `<label class="check"><input type="checkbox" data-path="ingredients.${i}.optional" ${g.optional ? "checked" : ""}> Tùy chọn</label>`)).join("") + addBtn("ingredients", "+ Thêm nguyên liệu"))}
      ${section(`Các bước nấu (${d.cookingSteps.length}/100)`, d.cookingSteps.map((s, i) => rowBox("Bước " + (i + 1), "cookingSteps", s.clientKey, i, `Bước ${i + 1}${s.title ? " (" + s.title + ")" : ""}`,
        input(`cookingSteps.${i}.title`, "Tiêu đề", s.title) + input(`cookingSteps.${i}.durationSeconds`, "Thời lượng (giây)", s.durationSeconds, { type: "number" }) +
        input(`cookingSteps.${i}.instruction`, "Hướng dẫn", s.instruction, { rows: 3, wide: true, required: true }) + input(`cookingSteps.${i}.tip`, "Mẹo", s.tip, { wide: true }), d.cookingSteps.length, `<span class="badge plain num">${esc(s.clientKey)}</span>`)).join("") + addBtn("cookingSteps", "+ Thêm bước"))}
      ${section("Dinh dưỡng", d.nutrition ? `<div class="form-grid">${[["calories", "Calo"], ["proteinG", "Đạm (g)"], ["carbsG", "Carb (g)"], ["fatG", "Béo (g)"], ["fiberG", "Xơ (g)"], ["sugarG", "Đường (g)"], ["sodiumMg", "Natri (mg)"]].map(([k, l]) => input("nutrition." + k, l, d.nutrition[k], { type: "number" })).join("")}${input("nutrition.servingUnit", "Đơn vị khẩu phần", d.nutrition.servingUnit)}</div><button type="button" class="btn btn-danger-outline" data-action="drop-nutrition">Xóa phần dinh dưỡng</button><p class="hint">Lưu không có dinh dưỡng sẽ xóa dữ liệu cũ.</p>` : '<button type="button" class="btn btn-outline" data-action="add-nutrition">+ Khai báo dinh dưỡng</button>')}
      ${section(`Hình ảnh (${d.images.length}/50)`, d.images.map((m, i) => {
        const covBadge = m.primary ? badge("sage", "Ảnh chính (Primary)") : m.clientKey === coverKey ? badge("butter", "Ảnh bìa hiển thị (Fallback)") : "";
        return rowBox("Ảnh " + (i + 1), "images", m.clientKey, i, `Ảnh ${i + 1} (${m.imageType})`,
          `<figure class="field"><img class="cover" src="${m.imageUrl}" alt=""><figcaption class="hint">${esc(m.cloudinaryPublicId)}</figcaption></figure>` +
          input(`images.${i}.imageType`, "Loại", m.imageType, { options: [["COVER", "COVER"], ["GALLERY", "GALLERY"], ["STEP", "STEP"]] }) +
          (m.imageType === "STEP" ? input(`images.${i}.stepClientKey`, "Thuộc bước", m.stepClientKey || "", { options: [["", "Chọn bước"], ...d.cookingSteps.map((st, k) => [st.clientKey, `Bước ${k + 1}${st.title ? " — " + st.title : ""}`])], hint: m._orphanedStep ? "Bước liên kết trước đó đã bị xóa; hãy chọn bước khác hoặc đổi loại ảnh." : "" }) : "") +
          input(`images.${i}.altText`, "Mô tả ảnh (alt)", m.altText) +
          `<label class="check"><input type="checkbox" data-path="images.${i}.primary" ${m.primary ? "checked" : ""}> Ảnh chính (tối đa 1)</label>`, d.images.length, covBadge);
      }).join("") + addBtn("images", "+ Tải ảnh (mô phỏng)") + '<p class="hint">Thật: upload <code>RECIPE_IMAGE</code> (JPEG/PNG/WebP ≤5MB) vào staging rồi mới lưu công thức.</p>')}
      <details class="payload" ${state.payloadOpen ? "open" : ""}><summary>Mô phỏng (không thuộc UI): payload ${isNew ? "POST" : "PUT"} sẽ gửi</summary><pre id="payload">${payloadText()}</pre></details>
      <div class="action-bar"><p class="muted" id="dirty-bar-note">${state.draft.dirty ? "● Có thay đổi chưa lưu — chưa tự động lưu" : "Chưa có thay đổi"}</p><div class="actions">
        <a class="btn btn-outline" href="${isNew ? "#/admin/recipes" : "#/admin/recipes/" + key}">Hủy</a>
        <button type="submit" class="btn btn-primary" ${conflict ? "disabled" : ""}>${isNew ? "Tạo bản nháp" : "Lưu thay đổi"}</button></div></div></form>`;
  }
  const orNull = (v) => (v === "" || v === undefined || v === null ? null : v);
  const num = (v) => (orNull(v) === null ? null : +v);
  function toPayload(d, isNew) {
    const n = d.nutrition;
    syncStepAndImageLinks(d);
    return {
      ...(isNew ? { recipeCode: orNull(d.recipeCode) } : {}),
      title: d.title, slug: orNull(d.slug), summary: d.summary, description: d.description, categoryId: d.categoryId, difficulty: d.difficulty,
      prepTimeMinutes: num(d.prepTimeMinutes), cookTimeMinutes: num(d.cookTimeMinutes), servings: num(d.servings),
      ingredients: d.ingredients.map((g, i) => ({ ingredientId: orNull(g.ingredientId), ingredientName: orNull(g.ingredientName), groupName: orNull(g.groupName), quantity: num(g.quantity), unit: orNull(g.unit), preparationNote: orNull(g.preparationNote), optional: !!g.optional, sortOrder: i })),
      cookingSteps: d.cookingSteps.map((c, i) => ({ stepNumber: i + 1, title: orNull(c.title), instruction: c.instruction, durationSeconds: num(c.durationSeconds), tip: orNull(c.tip) })),
      images: d.images.map((m, i) => ({ imageType: m.imageType, stepNumber: m.imageType === "STEP" ? num(m.stepNumber) : null, cloudinaryPublicId: m.cloudinaryPublicId, imageUrl: m.imageUrl, altText: orNull(m.altText), primary: !!m.primary, sortOrder: i })),
      nutrition: n ? Object.fromEntries(["calories", "proteinG", "carbsG", "fatG", "fiberG", "sugarG", "sodiumMg"].map((k) => [k, num(n[k])]).concat([["servingUnit", orNull(n.servingUnit)]])) : null,
      tags: d.tagText.split(",").map((t) => t.trim()).filter(Boolean),
      ...(isNew ? {} : { version: d.version }),
    };
  }
  const payloadText = () => esc(JSON.stringify(toPayload(state.draft.data, state.draft.key === "new"), (k, v) => (k === "imageUrl" ? "<url ảnh fixture>" : v), 2));
  function moveRow(kind, i, dir) {
    const d = state.draft.data, j = dir === "up" ? i - 1 : i + 1, list = d[kind];
    if (j < 0 || j >= list.length) return;
    const moved = list[i];
    [list[i], list[j]] = [list[j], list[i]];
    syncStepAndImageLinks(d);
    state.draft.dirty = true;
    state.draft.errors = {};
    render(true);
    const same = document.getElementById(`mv-${kind}-${moved.clientKey}-${dir}`);
    (same && !same.disabled ? same : document.getElementById(`mv-${kind}-${moved.clientKey}-${dir === "up" ? "down" : "up"}`)).focus();
    $("#announce").textContent = `${kind === "cookingSteps" ? "Bước" : "Ảnh"} đã chuyển tới vị trí ${j + 1} trên ${list.length}.${kind === "cookingSteps" ? " Ảnh STEP liên kết giữ nguyên theo clientKey và tự cập nhật stepNumber." : ""} Có thay đổi chưa lưu.`;
  }
  function validate(d) {
    const e = {};
    syncStepAndImageLinks(d);
    const html = (v) => /<[^>]*>|javascript:/i.test(v || "");
    if (!d.title.trim()) e.title = "Tên công thức không được để trống";
    else if (d.title.length > 200) e.title = "Tên tối đa 200 ký tự";
    else if (html(d.title)) e.title = "Tên không được chứa HTML";
    if (d.slug && !/^[a-z0-9]+(-[a-z0-9]+)*$/.test(d.slug)) e.slug = "Slug phải là kebab-case";
    if (d.recipeCode && !/^[A-Za-z0-9][A-Za-z0-9_-]*$/.test(d.recipeCode)) e.recipeCode = "Mã chỉ gồm chữ, số, _ và -";
    if (!d.categoryId) e.categoryId = "Chọn danh mục";
    if (!d.difficulty) e.difficulty = "Chọn độ khó";
    for (const [k, min, label] of [["prepTimeMinutes", 0, "Thời gian sơ chế"], ["cookTimeMinutes", 0, "Thời gian nấu"], ["servings", 1, "Khẩu phần"]])
      if (d[k] === "" || !Number.isInteger(+d[k]) || +d[k] < min) e[k] = `${label} phải là số nguyên ≥ ${min}`;
    if ((d.summary || "").length > 500) e.summary = "Tóm tắt tối đa 500 ký tự";
    const seen = new Set();
    d.ingredients.forEach((g, i) => {
      const name = (g.ingredientName || "").trim();
      if (!g.ingredientId && !name) e[`ingredients.${i}.ingredientName`] = `Nguyên liệu ${i + 1}: cần tên`;
      const k = g.ingredientId || name.toLowerCase();
      if (k && seen.has(k)) e[`ingredients.${i}.ingredientName`] = `Nguyên liệu ${i + 1}: bị trùng`;
      seen.add(k);
      if (g.quantity !== null && g.quantity !== "" && +g.quantity <= 0) e[`ingredients.${i}.quantity`] = `Nguyên liệu ${i + 1}: số lượng phải > 0`;
    });
    d.cookingSteps.forEach((s, i) => { if (!(s.instruction || "").trim()) e[`cookingSteps.${i}.instruction`] = `Bước ${i + 1}: cần hướng dẫn`; });
    d.images.forEach((m, i) => { if (m.imageType === "STEP" && !m.stepNumber) e[`images.${i}.stepClientKey`] = `Ảnh ${i + 1}: chọn bước nấu hợp lệ`; });
    if (d.images.filter((m) => m.primary).length > 1) e["images.0.altText"] = "Chỉ được một ảnh chính";
    if (["PUBLISHED", "PENDING_REVIEW"].includes(d.status) && (!d.ingredients.length || !d.cookingSteps.length)) e.title = "Công thức ở trạng thái này cần ít nhất 1 nguyên liệu và 1 bước";
    return e;
  }
  function save() {
    const dr = state.draft, d = dr.data;
    dr.errors = validate(d);
    if (Object.keys(dr.errors).length) { render(true); return $("#error-summary").focus(); }
    const outcome = takeSubmit();
    if (genericFailure(outcome)) return;
    if ((outcome === "version" || outcome === "conflict") && dr.key !== "new") {
      const server = F.recipes.find((x) => x.id === dr.key);
      bump(server);
      dr.conflict = true;
      dr.serverVersion = server.version;
      dr.copied = false;
      render(true);
      $("#announce").textContent = `Xung đột 409 RECIPE_VERSION_CONFLICT. Máy chủ đang ở v${server.version}. Toàn bộ dữ liệu bạn đang sửa được giữ nguyên.`;
      return $("#editor-conflict-box button").focus();
    }
    let r = F.recipes.find((x) => x.id === dr.key);
    const now = new Date().toISOString();
    if (!r) {
      r = { id: "r-" + (F.recipes.length + 1), recipeCode: d.recipeCode || "RCP-" + (1001 + F.recipes.length), author: F.brief(F.currentUserId), status: "DRAFT", sourceType: "MANUAL", reviewedBy: null, reviewedAt: null, rejectionReason: null, publishedAt: null, archivedAt: null, createdAt: now, version: -1, _etag: "", _altEtagSeq: 0, _deleted: false };
      F.recipes.push(r);
    }
    const payload = toPayload(d, dr.key === "new");
    window.__lastPayload = clone(payload);
    for (const k of ["title", "summary", "description", "difficulty", "ingredients", "cookingSteps", "images", "nutrition"]) r[k] = clone(payload[k]);
    r.slug = d.slug || r.slug || "cong-thuc-" + r.id;
    r.category = F.categories.find((c) => c.id === d.categoryId);
    for (const k of ["prepTimeMinutes", "cookTimeMinutes", "servings"]) r[k] = +d[k];
    r.totalTimeMinutes = r.prepTimeMinutes + r.cookTimeMinutes;
    r.tags = d.tagText.split(",").map((t) => t.trim()).filter(Boolean).slice(0, 20).map((name, i) => ({ id: "t-" + i, name, slug: name.toLowerCase().replace(/\s+/g, "-") }));
    bump(r);
    addLog(r, dr.key === "new" ? "CREATE" : "EDIT", dr.key === "new" ? null : r.status);
    state.draft = null;
    toast(dr.key === "new" ? "Đã tạo bản nháp" : "Đã lưu thay đổi");
    location.hash = "#/admin/recipes/" + r.id;
  }
  function afterRemoveStep(d, removedStepKey) {
    const affected = d.images.filter((m) => m.imageType === "STEP" && m.stepClientKey === removedStepKey);
    affected.forEach((m) => { m.stepClientKey = ""; m.stepNumber = null; m._orphanedStep = true; });
    syncStepAndImageLinks(d);
    $("#announce").textContent = affected.length
      ? `Đã xóa bước nấu. ${affected.length} ảnh STEP liên kết trước đó cần được chọn lại bước hoặc đổi loại ảnh.`
      : `Đã xóa bước nấu. Còn ${d.cookingSteps.length} bước (đánh số lại 1..${d.cookingSteps.length}).`;
  }

  /* ---------- Users ---------- */
  function searchUsers() {
    const f = state.uf, q = f.q.trim().toLowerCase();
    const [key, dir] = f.sort.split(",");
    return F.users.filter((u) => (!f.status || u.status === f.status) && (!f.role || u.roles.includes(f.role)) && (!f.emailVerified || String(u.emailVerified) === f.emailVerified) &&
      (!q || [u.email, u.username, u.fullName].some((s) => (s || "").toLowerCase().includes(q))))
      .sort((a, b) => String(a[key] || "").localeCompare(String(b[key] || ""), "vi") * (dir === "desc" ? -1 : 1));
  }
  const verified = (u) => badge(u.emailVerified ? "sage" : "butter", u.emailVerified ? "Đã xác minh" : "Chưa xác minh");
  const you = (u) => (u.id === F.currentUserId ? ' <span class="badge plain">Bạn (Đang đăng nhập)</span>' : "");
  const userLink = (u) => `<a class="title-link" href="#/admin/users/${u.id}">${esc(u.fullName)}</a>${you(u)}<br><span class="muted">${esc(u.username || "chưa đặt username")}</span>`;
  const userView = (u) => `<a class="btn btn-outline" href="#/admin/users/${u.id}" aria-label="Xem ${esc(u.fullName)}">Xem</a>`;
  function userResults() {
    const list = searchUsers();
    if (!list.length) return `<div class="state"><h2>Không có kết quả</h2><p>Không người dùng nào khớp bộ lọc.</p><button type="button" class="btn btn-outline" data-action="reset" data-scope="u">Xóa bộ lọc</button></div>`;
    const { rows, meta } = paginate(list, state.uf);
    return `<div class="table-wrap"><table aria-label="Danh sách người dùng">
      <colgroup><col style="width:18%"><col style="width:20%"><col style="width:12%"><col style="width:13%"><col style="width:15%"><col style="width:13%"><col style="width:9%"></colgroup>
      <thead><tr><th>Người dùng</th><th>Email</th><th>Vai trò</th><th>Trạng thái</th><th>Xác minh</th><th>Đăng nhập cuối</th><th><span class="sr-only">Thao tác</span></th></tr></thead>
      <tbody>${rows.map((u) => `<tr><td>${userLink(u)}</td><td>${esc(u.email)}</td><td>${roleBadges(u)}</td><td>${badge(...USTATUS[u.status])}</td><td>${verified(u)}</td><td class="num">${fmt(u.lastLoginAt)}</td><td>${userView(u)}</td></tr>`).join("")}</tbody></table></div>
      <div class="cards">${rows.map((u) => `<article class="item"><div>${userLink(u)}</div><p class="muted">${esc(u.email)}</p><div class="actions">${roleBadges(u)} ${badge(...USTATUS[u.status])} ${verified(u)}</div><p class="muted">Tạo ${fmt(u.createdAt)}<br>Đăng nhập cuối ${fmt(u.lastLoginAt)}</p>${userView(u)}</article>`).join("")}</div>
      ${pager("u", meta, "người dùng")}`;
  }
  function userList() {
    const f = state.uf;
    return `<div class="page-head"><div><p class="eyebrow">Tài khoản</p><h1>Quản lý người dùng</h1><p class="muted">Trạng thái và vai trò. Không có chức năng xóa người dùng.</p></div></div>
      <div class="card"><form role="search" class="${state.open.u ? "show-filters" : ""}" data-noop><div class="filters">
      ${txt("u", "q", "Tìm kiếm", f.q, "Tên, username, email", "search")}
      ${sel("u", "role", "Vai trò", [["", "Tất cả"], ["ADMIN", "ADMIN"], ["USER", "USER"]], f.role)}
      ${sel("u", "status", "Trạng thái", [["", "Tất cả"], ...Object.entries(USTATUS).map(([k, v]) => [k, v[1]])], f.status)}
      ${sel("u", "emailVerified", "Xác minh email", [["", "Tất cả"], ["true", "Đã xác minh"], ["false", "Chưa xác minh"]], f.emailVerified)}
      ${sel("u", "sort", "Sắp xếp", [["createdAt,desc", "Mới tạo nhất"], ["fullName,asc", "Tên A → Z"], ["email,asc", "Email A → Z"], ["lastLoginAt,desc", "Đăng nhập gần nhất"]], f.sort)}
      </div><div class="filter-foot"><span></span><button type="button" class="btn btn-ghost" data-action="reset" data-scope="u">Đặt lại bộ lọc</button></div>${filterToggle("u")}</form></div>
      <div class="card" id="results">${userResults()}</div>`;
  }
  function userDetail(u) {
    const self = u.id === F.currentUserId;
    const sbtn = (to, label, cls) => (u.status === to ? "" : `<button type="button" class="btn ${cls}" data-action="user-status" data-id="${u.id}" data-to="${to}" ${self && to !== "ACTIVE" ? 'disabled aria-describedby="self-note"' : ""}>${label}</button>`);
    return `<div class="page-head"><div><p class="eyebrow">Người dùng</p><h1>${esc(u.fullName)}</h1><div>${badge(...USTATUS[u.status])} ${roleBadges(u)}${you(u)}</div></div><div class="actions"><a class="btn btn-outline" href="#/admin/users">← Danh sách</a></div></div>
      ${self ? '<p class="alert info" id="self-note">Đây là tài khoản bạn đang đăng nhập (<strong>Bạn (Đang đăng nhập)</strong>). Các nút tự khóa, tự vô hiệu hóa và gỡ vai trò ADMIN đã bị vô hiệu hóa ở giao diện; kiểm soát tại Backend (<code>422 SELF_ADMIN_ACTION_NOT_ALLOWED</code> / <code>409 LAST_ACTIVE_ADMIN_REQUIRED</code>) vẫn luôn là lớp thực thi có thẩm quyền tối hậu.</p>' : ""}
      <div class="detail"><div class="stack">
      ${section("Thông tin định danh", facts([["Họ tên", esc(u.fullName)], ["Username", esc(u.username || "—")], ["Email", esc(u.email)], ["Xác minh", verified(u)], ["Xác minh lúc", fmt(u.emailVerifiedAt)], ["Giới thiệu", esc(u.bio || "—")]]))}
      ${section("Thông tin tài khoản", facts([["Tạo lúc", fmt(u.createdAt)], ["Cập nhật", fmt(u.updatedAt)], ["Đăng nhập cuối", fmt(u.lastLoginAt)]]))}
      </div><div class="stack">
      ${section("Trạng thái tài khoản", `<div>${badge(...USTATUS[u.status])}</div><div class="actions">${sbtn("ACTIVE", "Kích hoạt lại", "btn-primary")}${sbtn("LOCKED", "Khóa", "btn-outline")}${sbtn("DISABLED", "Vô hiệu hóa", "btn-danger-outline")}</div>${self ? '<p class="hint">Bị chặn: không thể tự khóa hoặc tự vô hiệu hóa (Backend trả 422).</p>' : ""}`)}
      ${section("Vai trò", `<form id="role-form" data-id="${u.id}"><fieldset style="border:0;margin:0;padding:0"><legend class="sr-only">Vai trò được gán</legend>
        ${["USER", "ADMIN"].map((role) => `<label class="check"><input type="checkbox" name="role" value="${role}" ${u.roles.includes(role) ? "checked" : ""} ${self && role === "ADMIN" ? 'disabled aria-describedby="self-note"' : ""}> ${role}</label>`).join("")}
        </fieldset>${self ? '<p class="hint">ADMIN bị khóa lựa chọn: không thể tự hạ quyền (Backend trả 422).</p>' : ""}<p class="err" id="role-err" aria-live="polite"></p><button type="submit" class="btn btn-primary">Lưu vai trò</button></form>`)}
      </div></div>`;
  }
  function userMutation(u, { title, note, confirm, tone, apply, endsSession, from }) {
    dialog({
      title, confirm, tone, alert: tone === "danger", from,
      body: `<p><strong>${esc(u.fullName)}</strong><br><span class="muted">${esc(u.email)}</span></p><div class="alert">${note}</div>`,
      onConfirm: (box, button) => {
        button.disabled = true;
        button.textContent = "Đang xử lý…";
        setTimeout(() => {
          const outcome = takeSubmit();
          if (genericFailure(outcome)) return;
          const fail = { "last-admin": ["409 LAST_ACTIVE_ADMIN_REQUIRED", "Phải còn ít nhất một quản trị viên đang hoạt động. Có thể một Admin khác vừa thay đổi quyền. Không có gì được lưu."],

          }[outcome];
          if (fail) return dialog({ title: "Không thể thay đổi", alert: true, body: errorBody(fail[0], fail[1]), cancel: "Đóng" });
          const reloadUser = () => { closeDialog(false); render(true); $("#view").focus({ preventScroll: true }); };
          if (outcome === "version" || outcome === "conflict") {
            if (u.id !== F.currentUserId) u.status = u.status === "ACTIVE" ? "LOCKED" : "ACTIVE";
            u.updatedAt = new Date().toISOString();
            return dialog({ title: "Tài khoản đã thay đổi", alert: true, confirm: "Tải lại và xem lại", cancel: "",
              body: outcome === "conflict"
                ? errorBody("409 USER_VERSION_CONFLICT", "Một Admin khác vừa thay đổi tài khoản này. Không có gì được lưu và không tự gửi lại.") + PROPOSED("WP04-E2A")
                : '<div class="alert danger" role="alert">Phát hiện bởi bước tải lại phía giao diện (best-effort): tài khoản khác với lúc bạn mở trang. Chưa gửi thao tác. Backend hiện không phát hiện xung đột này; thay đổi sau sẽ ghi đè thay đổi trước.</div>',
              onCancel: reloadUser, onConfirm: reloadUser });
          }
          apply();
          u.updatedAt = new Date().toISOString();
          closeDialog(false);
          if (endsSession) { state.view = "revoked"; $("#sc-view").value = "revoked"; }
          else toast("Đã cập nhật " + u.fullName);
          render(true);
          $("#view").focus();
        }, 250);
      },
    });
  }

  /* ---------- Router ---------- */
  function parse() {
    const p = location.hash.replace(/^#\/admin\//, "").split("/");
    if (p[0] === "users") return { area: "users", screen: p[1] ? "user" : "users", id: p[1] };
    if (p[1] === "review") return { area: "review", screen: p[2] ? "review" : "queue", id: p[2] };
    if (p[1] === "new") return { area: "recipes", screen: "edit", id: "new" };
    if (p[1]) return { area: "recipes", screen: p[2] === "edit" ? "edit" : p[2] === "history" ? "history" : "detail", id: p[1] };
    return { area: "recipes", screen: "recipes" };
  }
  const CRUMB = { recipes: "Công thức", detail: "Chi tiết công thức", edit: "Soạn công thức", history: "Lịch sử kiểm duyệt", queue: "Hàng đợi duyệt", review: "Duyệt công thức", users: "Người dùng", user: "Chi tiết người dùng" };
  function screen(route) {
    if (state.view !== "ready") return stateScreen(route);
    if (route.screen === "recipes") return recipeList();
    if (route.screen === "queue") return queue();
    if (route.screen === "users") return userList();
    if (route.screen === "user") {
      const u = F.users.find((x) => x.id === route.id);
      return u ? userDetail(u) : (state.view = "not-found", stateScreen(route));
    }
    const r = F.recipes.find((x) => x.id === route.id);
    if (route.screen === "edit") {
      if (route.id !== "new" && (!r || r._deleted)) { state.view = "not-found"; return stateScreen(route); }
      if (!state.draft || state.draft.key !== route.id) state.draft = newDraft(route.id === "new" ? null : r);
      return editor();
    }
    if (!r || (r._deleted && route.screen !== "history")) { state.view = "not-found"; return stateScreen(route); }
    return { detail, review, history }[route.screen](r);
  }
  function render(keepScroll) {
    closeMenu(false);
    const route = parse();
    renderSidebar(route);
    $("#crumbs").innerHTML = `Admin / <strong>${state.view === "forbidden" ? "403" : CRUMB[route.screen]}</strong>`;
    const y = scrollY;
    const active = document.activeElement && document.activeElement.id;
    $("#view").innerHTML = screen(route);
    $("#sc-view").value = state.view;
    $("#sim-self").hidden = !(state.view === "ready" && route.screen === "user" && route.id === F.currentUserId);
    scrollTo(0, keepScroll ? y : 0);
    if (keepScroll && active && document.getElementById(active)) document.getElementById(active).focus({ preventScroll: true });
  }
  function onHashChange() {
    if (!location.hash.startsWith("#/")) return;
    const leaving = state.draft && state.draft.dirty && state.hash.match(/(edit|new)$/) && location.hash !== state.hash;
    if (leaving) {
      const target = location.hash;
      history_.replaceState(null, "", state.hash);
      return void dialog({ title: "Bỏ thay đổi chưa lưu?", alert: true, confirm: "Bỏ thay đổi", tone: "danger", cancel: "Tiếp tục sửa", body: "<p>Những thay đổi trong form sẽ mất.</p>",
        onConfirm: () => { state.draft = null; closeDialog(false); location.hash = target; } });
    }
    if (!/(edit|new)$/.test(location.hash)) state.draft = null;
    state.hash = location.hash;
    state.hf.page = 0;
    state.reloaded = "";
    state.payloadOpen = false;
    if (!["forbidden", "revoked"].includes(state.view)) state.view = "ready";
    closeDialog(false);
    setNav(false);
    render();
  }
  const history_ = window.history;

  /* ---------- Events ---------- */
  function refreshResults() {
    const route = parse();
    $("#results").innerHTML = route.area === "users" ? userResults() : recipeResults();
  }
  const scopeFilters = (s) => ({ r: state.rf, u: state.uf, q: state.qf, h: state.hf }[s]);
  function setFilter(t) {
    const f = scopeFilters(t.dataset.filter), k = t.dataset.key;
    f[k] = t.type === "checkbox" ? t.checked : k === "size" ? +t.value : t.value;
    if (k !== "page") f.page = 0;
    if (["q", "h"].includes(t.dataset.filter)) render(true);
    else refreshResults();
    const again = document.getElementById(t.id);
    if (again && k === "size") again.focus({ preventScroll: true });
  }
  function setDraft(t) {
    const d = state.draft.data, parts = t.dataset.path.split(".");
    const obj = parts.slice(0, -1).reduce((o, k) => o[k], d);
    const key = parts[parts.length - 1];
    obj[key] = t.type === "checkbox" ? t.checked : t.value;
    if (key === "ingredientId") {
      const c = F.catalog.find((x) => x.id === t.value);
      obj.ingredientId = t.value || null;
      if (c) { obj.ingredientName = c.name; obj.unit = c.allowedUnits[0]; }
    }
    if (key === "primary" && t.checked) d.images.forEach((m) => { if (m !== obj) m.primary = false; });
    if (key === "stepClientKey") delete obj._orphanedStep;
    if (["imageType", "stepClientKey", "primary"].includes(key)) syncStepAndImageLinks(d);
    const wasClean = !state.draft.dirty;
    state.draft.dirty = true;
    if (state.payloadOpen) $("#payload").innerHTML = payloadText();
    if (["ingredientId", "imageType", "primary", "stepClientKey"].includes(key)) render(true);
    else if (wasClean) {
      const note = $("#dirty-bar-note"); if (note) note.textContent = "● Có thay đổi chưa lưu — chưa tự động lưu";
      const badgeEl = $("#dirty-indicator"); if (badgeEl) { badgeEl.className = "badge butter"; badgeEl.textContent = "● Có thay đổi chưa lưu"; }
    }
  }
  document.addEventListener("input", (e) => {
    const t = e.target;
    if (t.dataset.filter && ["search", "text", "number"].includes(t.type)) setFilter(t);
    else if (t.dataset.path && state.draft && t.type !== "checkbox" && t.tagName !== "SELECT") setDraft(t);
  });
  document.addEventListener("change", (e) => {
    const t = e.target;
    if (t.id === "sc-view") { state.view = t.value; render(); return; }
    if (t.id === "sc-submit") { state.submit = t.value; return; }
    if (t.dataset.filter && (t.tagName === "SELECT" || t.type === "checkbox")) setFilter(t);
    else if (t.dataset.path && state.draft && (t.type === "checkbox" || t.tagName === "SELECT")) setDraft(t);
  });
  document.addEventListener("submit", (e) => {
    e.preventDefault();
    if (e.target.id === "recipe-form") return save();
    if (e.target.id !== "role-form") return;
    const u = F.users.find((x) => x.id === e.target.dataset.id);
    const roles = [...e.target.querySelectorAll('[name="role"]:checked')].map((i) => i.value).sort();
    if (!roles.length) return void ($("#role-err").textContent = "Chọn ít nhất một vai trò.");
    if (roles.join() === [...u.roles].sort().join()) return toast("Vai trò không thay đổi");
    const self = u.id === F.currentUserId;
    userMutation(u, {
      title: self ? "Đổi vai trò của chính bạn?" : "Thay đổi vai trò?", confirm: "Xác nhận thay đổi", tone: self ? "danger" : "primary", from: e.submitter, endsSession: self,
      note: `Vai trò mới: <strong>${roles.join(", ")}</strong>. ${self ? "<strong>Bạn sẽ bị đăng xuất</strong> và phải đăng nhập lại." : "Refresh token của người này bị thu hồi. Access token cũ nhận <code>401 INVALID_ACCESS_TOKEN</code>; họ phải đăng nhập lại."}`,
      apply: () => { u.roles = roles; },
    });
  });
  document.addEventListener("click", (e) => {
    const link = e.target.closest('[data-action="retry-link"]');
    if (link) { state.view = "ready"; if (link.getAttribute("href") === location.hash) { e.preventDefault(); render(); } return; }
    if (e.target.id === "nav-backdrop") return setNav(false);
    const b = e.target.closest("[data-action]");
    if (!b) { if (menu && !menu.el.contains(e.target)) closeMenu(false); return; }
    const a = b.dataset.action, id = b.dataset.id;
    if (a === "open-nav") return setNav(true);
    if (a === "close-nav") return setNav(false);
    if (a === "recipe-menu") {
      if (menu && menu.from === b) return closeMenu();
      const r = F.recipes.find((x) => x.id === id);
      const item = (action, label, danger) => ({ action, label, danger, id });
      const items = r._deleted ? [item("restore", "Khôi phục về nháp"), item("go-history", "Lịch sử kiểm duyệt")] : [
        item("go-edit", "Sửa"),
        ...(r.status === "DRAFT" ? [item("go-detail", "Xem & xuất bản")] : []),
        ...(r.status === "PENDING_REVIEW" ? [item("go-review", "Duyệt / Từ chối")] : []),
        ...(r.status === "PUBLISHED" ? [item("archive", "Lưu trữ")] : []),
        ...(r.status === "ARCHIVED" ? [item("unarchive", "Bỏ lưu trữ về nháp")] : []),
        item("go-history", "Lịch sử kiểm duyệt"), "-", item("delete", "Xóa mềm", true)];
      return openMenu(b, items);
    }
    const from = menu ? menu.from : b;
    closeMenu(false);
    if (a.startsWith("go-")) location.hash = a === "go-review" ? "#/admin/recipes/review/" + id : "#/admin/recipes/" + id + (a === "go-detail" ? "" : "/" + a.slice(3));
    else if (SPEC[a]) lifecycle(a, id, from);
    else if (a === "page") { scopeFilters(b.dataset.scope).page = +b.dataset.to; if (["q", "h"].includes(b.dataset.scope)) render(true); else refreshResults(); }
    else if (a === "reset") { if (b.dataset.scope === "r") state.rf = blankRecipeFilters(); else state.uf = blankUserFilters(); render(true); }
    else if (a === "move-row") moveRow(b.dataset.kind, +b.dataset.index, b.dataset.dir);
    else if (a === "sim-self" || a === "sim-demote") dialog({ title: "Máy chủ từ chối yêu cầu", alert: true, cancel: "Đóng", from: b,
      body: errorBody("422 SELF_ADMIN_ACTION_NOT_ALLOWED", a === "sim-self" ? "Bạn không thể khóa hoặc vô hiệu hóa chính tài khoản của mình. Không có gì thay đổi." : "Bạn không thể gỡ vai trò ADMIN của chính mình. Không có gì thay đổi.") })
    ;
    else if (a === "toggle-filters") { state.open[b.dataset.scope] = !state.open[b.dataset.scope]; render(true); }
    else if (a === "clear-author") { state.rf.authorId = ""; state.rf.page = 0; render(true); }
    else if (a === "by-author") { state.rf = blankRecipeFilters(); state.rf.authorId = id; location.hash = "#/admin/recipes"; }
    else if (a === "retry" || a === "relogin") { state.view = "ready"; render(); $("#view").focus(); }
    else if (a === "fake") toast(b.dataset.msg);
    else if (a === "copy-draft-work") {
      const jsonText = JSON.stringify(toPayload(state.draft.data, state.draft.key === "new"), null, 2);
      if (navigator.clipboard && navigator.clipboard.writeText) navigator.clipboard.writeText(jsonText).catch(() => {});
      state.draft.copied = true;
      render(true);
      $("#announce").textContent = "Đã sao chép toàn bộ bản nháp đang sửa (JSON) trước khi tải lại.";
      toast("Đã sao chép dữ liệu đang sửa (JSON)");
    } else if (a === "confirm-reload-draft") {
      dialog({
        title: "Tải bản mới từ máy chủ?", alert: true, tone: "danger", confirm: "Xác nhận bỏ thay đổi & tải mới", cancel: "Quay lại giữ bản đang sửa", from: b,
        body: '<p>Toàn bộ thay đổi chưa lưu trong form sẽ bị xóa để nạp phiên bản mới nhất trên máy chủ. Hãy chắc chắn bạn đã bấm <strong>Sao chép bản đang sửa (JSON)</strong> nếu cần giữ lại nội dung.</p>',
        onConfirm: () => {
          closeDialog(false);
          state.draft = newDraft(F.recipes.find((x) => x.id === state.draft.key));
          render(true);
          $("#view").focus({ preventScroll: true });
          $("#announce").textContent = "Đã nạp phiên bản mới nhất từ máy chủ.";
          toast("Đã tải bản mới nhất");
        },
      });
    } else if (a === "add-row" || a === "remove-row" || a.endsWith("nutrition") || a === "reload-draft") {
      const d = state.draft.data, kind = b.dataset.kind;
      if (a === "reload-draft") state.draft = newDraft(F.recipes.find((x) => x.id === state.draft.key));
      else {
        if (a === "add-nutrition") d.nutrition = {};
        if (a === "drop-nutrition") d.nutrition = null;
        if (a === "add-row") {
          if (kind === "ingredients") d.ingredients.push({ clientKey: nextKey("ing"), ingredientId: null, ingredientName: "", groupName: "", quantity: "", unit: "", preparationNote: "", optional: false, sortOrder: d.ingredients.length });
          if (kind === "cookingSteps") { d.cookingSteps.push({ clientKey: nextKey("step"), stepNumber: d.cookingSteps.length + 1, title: "", instruction: "", durationSeconds: "", tip: "" }); syncStepAndImageLinks(d); }
          if (kind === "images") { d.images.push({ clientKey: nextKey("img"), stepClientKey: "", imageType: d.images.length ? "GALLERY" : "COVER", stepNumber: null, cloudinaryPublicId: "cookly/fixture/staged-" + (d.images.length + 1), imageUrl: F.art("#EEF2EB", "#D9825B"), altText: "", primary: !d.images.length, sortOrder: d.images.length }); syncStepAndImageLinks(d); }
        }
        if (a === "remove-row") {
          const i = +b.dataset.index;
          const removedKey = d[kind][i] ? d[kind][i].clientKey : null;
          d[kind].splice(i, 1);
          if (kind === "cookingSteps") afterRemoveStep(d, removedKey);
          else if (kind === "images") { syncStepAndImageLinks(d); $("#announce").textContent = `Đã gỡ ảnh thứ ${i + 1}. Còn ${d.images.length} ảnh.`; }
          else $("#announce").textContent = `Đã gỡ nguyên liệu thứ ${i + 1}.`;
        }
        state.draft.dirty = true;
        state.draft.errors = {};
      }
      render(true);
      if (a === "remove-row") $("#view").focus({ preventScroll: true });
    } else if (a === "user-status") {
      const u = F.users.find((x) => x.id === id), to = b.dataset.to;
      userMutation(u, {
        title: { ACTIVE: "Kích hoạt lại tài khoản?", LOCKED: "Khóa tài khoản?", DISABLED: "Vô hiệu hóa tài khoản?" }[to], confirm: "Xác nhận", tone: to === "ACTIVE" ? "primary" : "danger", from: b,
        note: to === "ACTIVE" ? "Người dùng đăng nhập lại được. Phiên cũ không được khôi phục." : `Refresh token bị thu hồi. Yêu cầu tiếp theo của họ nhận <code>403 ACCOUNT_${to}</code>.`,
        apply: () => { u.status = to; },
      });
    }
  });
  document.addEventListener("keydown", (e) => {
    if (dlg) {
      if (e.key === "Escape") { e.preventDefault(); dlg.cancel(); }
      else if (e.key === "Tab") trap(e, dlg.el);
      return;
    }
    if (menu) {
      const items = [...menu.el.querySelectorAll("button")], i = items.indexOf(document.activeElement);
      if (e.key === "Escape") closeMenu();
      else if (e.key === "ArrowDown") items[(i + 1) % items.length].focus();
      else if (e.key === "ArrowUp") items[(i - 1 + items.length) % items.length].focus();
      else if (e.key === "Home") items[0].focus();
      else if (e.key === "End") items[items.length - 1].focus();
      else if (e.key === "Tab") return closeMenu();
      else return;
      e.preventDefault();
      return;
    }
    if (navOpen) {
      if (e.key === "Escape") setNav(false);
      else if (e.key === "Tab") trap(e, $("#sidebar"));
    }
  });
  document.addEventListener("toggle", (e) => {
    if (!e.target.classList || !e.target.classList.contains("payload")) return;
    state.payloadOpen = e.target.open;
    if (e.target.open) $("#payload").innerHTML = payloadText();
  }, true);
  addEventListener("resize", () => { closeMenu(false); if (innerWidth >= 1024) setNav(false); });
  addEventListener("beforeunload", (e) => { if (state.draft && state.draft.dirty) { e.preventDefault(); e.returnValue = ""; } });
  addEventListener("hashchange", onHashChange);
  $(".skip-link").addEventListener("click", (e) => { e.preventDefault(); $("#view").focus(); });
  if (!location.hash.startsWith("#/")) history_.replaceState(null, "", "#/admin/recipes");
  state.hash = location.hash;
  render();
})();
