// The settings screen inside Shopify admin (embedded app): connect the store to the brand with its code,
// match products (flow 2), choose delivery options at checkout (flow 6) and the location that holds each
// city's stock (flow 4), and see recent orders and sync errors. Built with App Bridge and Polaris web
// components from Shopify's CDN, so it needs no build step.

/** Escapes text for HTML. */
export function escapeHtml(text: string): string {
  return text.replace(
    /[&<>"']/g,
    (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c] ?? c,
  );
}

/** The page for the embedded app. */
export function homePage(apiKey: string): string {
  return `<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8" />
<meta name="viewport" content="width=device-width, initial-scale=1" />
<meta name="shopify-api-key" content="${escapeHtml(apiKey)}" />
<title>Micro Stockist</title>
<script src="https://cdn.shopify.com/shopifycloud/app-bridge.js"></script>
<script src="https://cdn.shopify.com/shopifycloud/polaris.js"></script>
<style>
  body { margin: 0; }
  table { width: 100%; border-collapse: collapse; font-size: 13px; }
  th, td { text-align: left; padding: 8px 6px; border-bottom: 1px solid #e3e3e3; vertical-align: middle; }
  th { color: #616161; font-weight: 500; }
  select, input[type=number] { font: inherit; padding: 6px; border: 1px solid #c9c9c9; border-radius: 8px; max-width: 100%; }
  .muted { color: #616161; }
  .row { display: flex; gap: 12px; align-items: center; flex-wrap: wrap; margin: 8px 0; }
  .hidden { display: none; }
</style>
</head>
<body>
<s-page heading="Micro Stockist">
  <s-banner id="message" class="hidden"></s-banner>

  <s-section id="loading" heading="Loading">
    <s-paragraph>Getting your Micro Stockist connection… The first visit after a quiet spell can take up to two minutes while our servers wake up.</s-paragraph>
  </s-section>

  <s-section id="connect" class="hidden" heading="Connect your brand">
    <s-paragraph>Open the Micro Stockist brand portal, go to <b>Shopify</b> and press <b>Make a connection code</b>. Paste the code here.</s-paragraph>
    <div class="row">
      <s-text-field id="code" label="Connection code" placeholder="MS-XXXX-XXXX"></s-text-field>
      <s-button id="link" variant="primary">Connect</s-button>
    </div>
  </s-section>

  <div id="connected" class="hidden">
    <s-section heading="Connection">
      <s-paragraph id="status"></s-paragraph>
    </s-section>

    <s-section heading="Products">
      <s-paragraph class="muted">Orders are sent to Micro Stockist only when every item is matched to one of your products. Unmatched items are ignored.</s-paragraph>
      <div class="row"><span id="matched"></span><s-button id="sync">Read products again</s-button></div>
      <table><thead><tr><th>Shopify product</th><th>Barcode</th><th>Micro Stockist product</th></tr></thead><tbody id="variants"></tbody></table>
    </s-section>

    <s-section heading="Delivery at checkout">
      <s-paragraph class="muted">Shown to customers whose PIN code we serve, when we hold every item in their cart. Leave a price empty to charge our fee.</s-paragraph>
      <div class="row"><label><input type="checkbox" id="offerSameDay" /> Same-day delivery</label>
        <label>Price (₹) <input type="number" id="sameDayRate" min="0" step="1" /></label></div>
      <div class="row"><label><input type="checkbox" id="offerExpress" /> Express delivery (within 2 hours)</label>
        <label>Price (₹) <input type="number" id="expressRate" min="0" step="1" /></label></div>
      <s-button id="saveDelivery" variant="primary">Save delivery options</s-button>
    </s-section>

    <s-section heading="Stock location">
      <s-paragraph class="muted">The Shopify location that shows the stock we hold for you in each city.</s-paragraph>
      <div id="locations"></div>
    </s-section>

    <s-section heading="Recent orders">
      <table><thead><tr><th>Order</th><th>Status</th><th>Details</th></tr></thead><tbody id="orders"></tbody></table>
    </s-section>

    <s-section heading="Sync errors">
      <ul id="errors"></ul>
    </s-section>
  </div>
</s-page>
<script type="module">
${CLIENT_SCRIPT}
</script>
</body>
</html>`;
}

// Runs in the browser inside Shopify admin. Text from the backend is set with textContent only.
const CLIENT_SCRIPT = String.raw`
const $ = (id) => document.getElementById(id);
const rupees = (paise) => (paise == null ? "" : String(Math.round(paise / 100)));
const paise = (value) => (value === "" || value == null ? null : Math.round(Number(value) * 100));

const pause = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

// Our servers sleep when idle and answer 502-504 while waking, so those are retried for about two minutes.
async function api(method, path, body) {
  let response;
  for (let attempt = 0; ; attempt++) {
    const token = await shopify.idToken();
    response = await fetch("/api/" + path, {
      method,
      headers: { Authorization: "Bearer " + token, ...(body ? { "Content-Type": "application/json" } : {}) },
      body: body ? JSON.stringify(body) : undefined,
    }).catch(() => null);
    const waking = !response || [502, 503, 504].includes(response.status);
    if (!waking) break;
    if (attempt >= 12) throw new Error("Micro Stockist isn't answering right now. Please reload in a few minutes.");
    await pause(10000);
  }
  const data = await response.json().catch(() => ({}));
  if (!response.ok) throw new Error(data.message || "Something went wrong. Please try again.");
  return data;
}

function say(text, tone) {
  const banner = $("message");
  banner.textContent = text;
  banner.setAttribute("tone", tone || "info");
  banner.classList.toggle("hidden", !text);
}

function cell(row, text) {
  const td = document.createElement("td");
  td.textContent = text == null ? "" : String(text);
  row.appendChild(td);
  return td;
}

function render(view) {
  $("loading").classList.add("hidden");
  const linked = view.status === "ACTIVE";
  $("connect").classList.toggle("hidden", linked);
  $("connected").classList.toggle("hidden", !linked);
  if (!linked) return;
  $("status").textContent = "Connected to " + (view.brandName || "your brand") + ". " +
    (view.deliveryOptions && view.deliveryOptions.active ? "Same-day delivery is offered at your checkout." : "Setting up delivery options at checkout…");
  $("matched").textContent = view.mappedCount + " of " + view.variantCount + " Shopify variants matched";

  const d = view.deliveryOptions;
  if (d) {
    $("offerSameDay").checked = d.offerSameDay;
    $("offerExpress").checked = d.offerExpress;
    $("sameDayRate").value = rupees(d.sameDayRatePaise);
    $("expressRate").value = rupees(d.expressRatePaise);
    $("sameDayRate").placeholder = "Our fee: " + rupees(d.defaultSameDayPaise);
    $("expressRate").placeholder = "Our fee: " + rupees(d.defaultExpressPaise);
  }

  const orders = $("orders");
  orders.replaceChildren();
  for (const o of view.recentOrders) {
    const tr = document.createElement("tr");
    cell(tr, o.shopifyOrderName);
    cell(tr, o.status === "IMPORTED" ? "Delivering (" + o.tracking.toLowerCase() + ")" : "Your own shipping");
    cell(tr, o.reason || "");
    orders.appendChild(tr);
  }
  const errors = $("errors");
  errors.replaceChildren();
  for (const e of view.syncErrors) {
    const li = document.createElement("li");
    li.textContent = new Date(e.at).toLocaleString() + ": " + e.message;
    errors.appendChild(li);
  }
  if (!view.syncErrors.length) {
    const li = document.createElement("li");
    li.textContent = "None";
    errors.appendChild(li);
  }
  renderLocations(view.locations);
}

function renderLocations(cities) {
  const box = $("locations");
  box.replaceChildren();
  for (const city of cities) {
    const row = document.createElement("div");
    row.className = "row";
    const label = document.createElement("span");
    label.textContent = city.cityName + ": " + (city.locationName || "created on the first stock update");
    const change = document.createElement("s-button");
    change.textContent = "Change";
    change.addEventListener("click", () => chooseLocation(row, city));
    row.append(label, change);
    box.appendChild(row);
  }
}

async function chooseLocation(row, city) {
  try {
    const options = await api("GET", "locations");
    const select = document.createElement("select");
    for (const o of options) {
      const option = document.createElement("option");
      option.value = o.locationGid;
      option.textContent = o.name;
      option.selected = o.locationGid === city.locationGid;
      select.appendChild(option);
    }
    const save = document.createElement("s-button");
    save.textContent = "Save";
    save.addEventListener("click", async () => {
      render(await api("PUT", "locations", { cityId: city.cityId, locationGid: select.value }));
      say("Stock location saved. Stock will update in a moment.", "success");
    });
    row.append(select, save);
  } catch (e) { say(e.message, "critical"); }
}

async function loadVariants() {
  const { variants, skus } = await api("GET", "variants");
  const body = $("variants");
  body.replaceChildren();
  for (const v of variants) {
    const tr = document.createElement("tr");
    cell(tr, v.productTitle + (v.variantTitle ? " · " + v.variantTitle : ""));
    cell(tr, v.barcode || v.sku || "");
    const td = document.createElement("td");
    const select = document.createElement("select");
    const none = document.createElement("option");
    none.value = "";
    none.textContent = "Not matched (ignored)";
    select.appendChild(none);
    for (const s of skus) {
      const option = document.createElement("option");
      option.value = s.id;
      option.textContent = s.label;
      option.selected = s.id === v.skuId;
      select.appendChild(option);
    }
    select.addEventListener("change", async () => {
      try {
        await api("PUT", "variants/mapping", { variantGid: v.variantGid, skuId: select.value || null });
        say("Saved.", "success");
        await load(false);
      } catch (e) { say(e.message, "critical"); }
    });
    td.appendChild(select);
    tr.appendChild(td);
    body.appendChild(tr);
  }
}

async function load(withVariants = true) {
  const view = await api("GET", "connection");
  render(view);
  if (view.status === "ACTIVE" && withVariants) await loadVariants();
}

$("link").addEventListener("click", async () => {
  try {
    await api("POST", "link", { code: $("code").value });
    say("Connected. Your products were matched by barcode where possible.", "success");
    await load();
  } catch (e) { say(e.message, "critical"); }
});
$("sync").addEventListener("click", async () => {
  try {
    const r = await api("POST", "products/sync");
    say("Read " + r.variants + " variants; " + r.mapped + " matched.", "success");
    await load();
  } catch (e) { say(e.message, "critical"); }
});
$("saveDelivery").addEventListener("click", async () => {
  try {
    render(await api("PUT", "delivery-options", {
      offerSameDay: $("offerSameDay").checked,
      offerExpress: $("offerExpress").checked,
      sameDayRatePaise: paise($("sameDayRate").value),
      expressRatePaise: paise($("expressRate").value),
    }));
    say("Delivery options saved.", "success");
  } catch (e) { say(e.message, "critical"); }
});

load().catch((e) => {
  $("loading").classList.add("hidden");
  say(e.message, "critical");
});
`;
