/**
 * Route `/shopify`: connect the brand's Shopify store, match its products, choose checkout delivery
 * options, and see imported orders and anything that failed to sync.
 *
 * Feature: shopify. App: Brand portal. Rules: BRP-01 (own brand only), BRP-02 (Fulfil plan only),
 * SHP-02 (only matched variants), SHP-03 (orders we can't deliver stay with the brand).
 */
import type { components } from "@microstock/api-client";
import { Card, StatusBadge } from "@microstock/ui";
import { BrandNav } from "@/features/shell/BrandNav";
import { formatWhen, orderBadge, syncKind } from "@/features/shopify/format";
import {
  DeliveryOptionsForm,
  LinkCodeForm,
  PushStockForm,
  SyncProductsForm,
} from "@/features/shopify/ShopifyForms";
import { VariantTable } from "@/features/shopify/VariantTable";
import { signedInBrand } from "@/features/stock/brand";

export const dynamic = "force-dynamic";

/** The Shopify page. */
export default async function ShopifyPage() {
  const { api, brand } = await signedInBrand();
  const path = { params: { path: { brandId: brand.id } }, cache: "no-store" as const };
  const { data: shop } = await api.GET("/api/v1/brands/{brandId}/shopify", path);
  if (!shop) throw new Error("The Shopify connection could not be loaded. Please refresh.");
  const active = shop.status === "ACTIVE";
  const mapping = active
    ? (await api.GET("/api/v1/brands/{brandId}/shopify/variants", path)).data
    : undefined;
  return (
    <main className="mx-auto flex max-w-5xl flex-col gap-gutter-xl p-card-pad md:p-desktop-pad">
      <BrandNav brandName={brand.displayName} plan={brand.plan} current="shopify" verified />
      <header className="flex flex-col gap-gutter-xs">
        <h1 className="text-display">Shopify</h1>
        <p className="text-small text-on-surface-variant">
          Orders from your Shopify store are delivered same-day by home stockists near the shopper. Stock and
          tracking go back to Shopify by themselves.
        </p>
      </header>
      {!shop.eligible ? (
        <Card className="flex flex-col gap-gutter-sm">
          <h2 className="text-heading">Not available yet</h2>
          <p className="text-small">{shop.eligibilityNote}</p>
        </Card>
      ) : active ? (
        <Connected shop={shop} />
      ) : (
        <Connect shop={shop} />
      )}
      {active && mapping ? (
        <Card className="flex flex-col gap-gutter-md">
          <div className="flex flex-wrap items-end justify-between gap-gutter-md">
            <div className="flex flex-col gap-gutter-xs">
              <h2 className="text-heading">Match your products</h2>
              <p className="text-small text-on-surface-variant">
                {shop.mappedCount} of {shop.variantCount} Shopify variants matched. Orders with an unmatched
                item stay with you to ship.
              </p>
            </div>
            <SyncProductsForm />
          </div>
          <VariantTable variants={mapping.variants} skus={mapping.skus} />
        </Card>
      ) : null}
      {active && shop.deliveryOptions ? (
        <section className="grid gap-gutter-xl md:grid-cols-2">
          <Card className="flex flex-col gap-gutter-md">
            <h2 className="text-heading">Delivery options at checkout</h2>
            <DeliveryOptionsForm {...shop.deliveryOptions} />
          </Card>
          <Card className="flex flex-col gap-gutter-md">
            <h2 className="text-heading">Stock on Shopify</h2>
            <p className="text-small text-on-surface-variant">
              Each city we deliver in is a location in your Shopify admin. Its stock is what our home
              stockists hold for you there, kept up to date as orders are packed and stock arrives.
            </p>
            <ul className="flex flex-col gap-gutter-xs text-small">
              {shop.locations.map((l) => (
                <li key={l.cityId}>
                  {l.cityName}: {l.locationName ?? "location is created with the first stock update"}
                </li>
              ))}
            </ul>
            <PushStockForm />
          </Card>
        </section>
      ) : null}
      {shop.status ? <Orders shop={shop} /> : null}
    </main>
  );
}

type Connection = components["schemas"]["ShopifyConnectionView"];

function Connect({ shop }: { readonly shop: Connection }) {
  return (
    <Card className="flex flex-col gap-gutter-md">
      <h2 className="text-heading">Connect your store</h2>
      {shop.status === "INACTIVE" ? (
        <StatusBadge
          status="issue"
          label={`Disconnected ${shop.uninstalledAt ? formatWhen(shop.uninstalledAt) : ""}`}
        />
      ) : null}
      <ol className="flex list-decimal flex-col gap-gutter-xs pl-gutter-lg text-small">
        <li>
          {shop.installUrl ? (
            <a
              href={shop.installUrl}
              target="_blank"
              rel="noreferrer"
              className="font-semibold text-primary underline"
            >
              Install the app on your Shopify store
            </a>
          ) : (
            "Install the Micro Stockist app on your Shopify store (ask us for the link)"
          )}
          .
        </li>
        <li>Make a connection code below.</li>
        <li>In Shopify admin, open the app and paste the code.</li>
      </ol>
      <LinkCodeForm />
    </Card>
  );
}

function Connected({ shop }: { readonly shop: Connection }) {
  return (
    <Card className="flex flex-wrap items-center justify-between gap-gutter-md">
      <div className="flex flex-col gap-gutter-xs">
        <span className="text-heading">{shop.shopName ?? shop.shopDomain}</span>
        <span className="text-small text-on-surface-variant">
          {shop.shopDomain}
          {shop.linkedAt ? ` · connected ${formatWhen(shop.linkedAt)}` : ""}
        </span>
      </div>
      <StatusBadge status="delivered" label="Connected" />
    </Card>
  );
}

function Orders({ shop }: { readonly shop: Connection }) {
  return (
    <section className="grid gap-gutter-xl md:grid-cols-2">
      <Card className="flex flex-col gap-gutter-md">
        <h2 className="text-heading">Recent Shopify orders</h2>
        {shop.recentOrders.length === 0 ? (
          <p className="text-small text-on-surface-variant">No orders from Shopify yet.</p>
        ) : (
          <ul className="flex flex-col gap-gutter-sm">
            {shop.recentOrders.map((o) => {
              const badge = orderBadge(o.status, o.tracking, o.cancelledOnShop);
              return (
                <li
                  key={`${o.shopifyOrderName}-${o.createdAt}`}
                  className="flex flex-col gap-gutter-xs text-small"
                >
                  <div className="flex items-center justify-between gap-gutter-sm">
                    <span className="font-semibold">
                      {o.shopifyOrderName} · {formatWhen(o.createdAt)}
                    </span>
                    <StatusBadge status={badge.status} label={badge.label} />
                  </div>
                  {o.reason ? <span className="text-caption text-on-surface-variant">{o.reason}</span> : null}
                </li>
              );
            })}
          </ul>
        )}
      </Card>
      <Card className="flex flex-col gap-gutter-md">
        <h2 className="text-heading">Sync problems</h2>
        {shop.syncErrors.length === 0 ? (
          <p className="text-small text-on-surface-variant">
            Nothing failed. We retry Shopify a few times before listing it here.
          </p>
        ) : (
          <ul className="flex flex-col gap-gutter-sm">
            {shop.syncErrors.map((e) => (
              <li key={`${e.kind}-${e.at}`} className="flex flex-col text-small">
                <span className="font-semibold">
                  {syncKind[e.kind] ?? e.kind} · {formatWhen(e.at)}
                </span>
                <span className="text-on-surface-variant">{e.message}</span>
              </li>
            ))}
          </ul>
        )}
        {shop.activity.length > 0 ? (
          <details className="text-small">
            <summary className="cursor-pointer text-on-surface-variant">Recent activity</summary>
            <ul className="flex flex-col gap-gutter-xs pt-gutter-sm">
              {shop.activity.map((e) => (
                <li key={`${e.kind}-${e.at}-${e.message}`}>
                  {formatWhen(e.at)} · {syncKind[e.kind] ?? e.kind}: {e.message}
                </li>
              ))}
            </ul>
          </details>
        ) : null}
      </Card>
    </section>
  );
}
