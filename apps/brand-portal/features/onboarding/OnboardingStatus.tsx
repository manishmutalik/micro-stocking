/**
 * Verification status after sign-up ("track verification" in the handover's onboarding feature):
 * the three checks with their state, the reason when one is rejected, and the store link once the
 * brand is verified (CAT-02).
 *
 * Feature: onboarding. App: Brand portal. Rules: CAT-02, CAT-05, BRP-04.
 */
import type { components } from "@microstock/api-client";
import { Card, StatusBadge, type Status } from "@microstock/ui";
import { DocumentUpload } from "./DocumentUpload";
import { planCopy } from "./plans";

type Brand = components["schemas"]["BrandView"];

const checkLook: Record<Brand["checks"][number]["status"], { status: Status; label: string }> = {
  MISSING: { status: "low_stock", label: "Upload needed" },
  PENDING: { status: "packing", label: "In review" },
  APPROVED: { status: "delivered", label: "Approved" },
  REJECTED: { status: "failed", label: "Please upload again" },
};

const dateFormat = new Intl.DateTimeFormat("en-IN", {
  day: "numeric",
  month: "long",
  timeZone: "Asia/Kolkata",
});

/** Props for {@link OnboardingStatus}. */
export interface OnboardingStatusProps {
  readonly brand: Brand;
  /** Base URL of the public Storefront app. */
  readonly storefrontUrl: string;
}

/** The status page body. */
export function OnboardingStatus({ brand, storefrontUrl }: OnboardingStatusProps) {
  const verified = brand.status === "VERIFIED";
  const storeLink = `${storefrontUrl.replace(/\/$/, "")}/${brand.slug}`;
  return (
    <div className="flex flex-col gap-gutter-xl">
      <Card className="flex flex-col gap-gutter-md">
        {verified ? (
          <>
            <StatusBadge status="delivered" label="Verified" />
            <h2 className="text-title">Your brand is verified</h2>
            {brand.plan === "STOREFRONT" ? (
              <p className="text-body">
                Your store link:{" "}
                <a href={storeLink} className="font-semibold underline">
                  {storeLink}
                </a>
              </p>
            ) : (
              <p className="text-body">You can connect your Shopify store when that feature opens.</p>
            )}
          </>
        ) : brand.status === "PENDING" ? (
          <>
            <StatusBadge status="packing" label="In review" />
            <h2 className="text-title">
              {brand.approvedChecks} of {brand.totalChecks} checks approved
            </h2>
            <p className="text-body text-on-surface-variant">
              Our team is checking your documents. Your products appear on the Storefront once all three are
              approved.
            </p>
          </>
        ) : (
          <>
            <StatusBadge status="failed" label={brand.status === "REJECTED" ? "Not approved" : "Suspended"} />
            <p className="text-body">{brand.statusReason ?? "Please contact us."}</p>
          </>
        )}
        <p className="text-small text-on-surface-variant">
          Plan: {planCopy[brand.plan].name}
          {brand.pendingPlan && brand.pendingPlanFrom
            ? ` · moving to ${planCopy[brand.pendingPlan].name} on ${dateFormat.format(new Date(brand.pendingPlanFrom))}`
            : ""}
        </p>
      </Card>
      <Card className="flex flex-col gap-gutter-lg">
        <h2 className="text-heading">Documents</h2>
        <ul className="flex flex-col gap-gutter-md">
          {brand.checks.map((check) => (
            <li
              key={check.check}
              className="flex flex-col gap-gutter-sm rounded-sm border border-outline p-gutter-lg"
            >
              <div className="flex flex-wrap items-center justify-between gap-gutter-md">
                <span className="flex flex-col">
                  <span className="text-body font-semibold">{check.label}</span>
                  {check.document ? (
                    <span className="text-caption text-on-surface-variant">{check.document.fileName}</span>
                  ) : null}
                </span>
                <StatusBadge status={checkLook[check.status].status} label={checkLook[check.status].label} />
              </div>
              {check.status === "REJECTED" && check.reviewNote ? (
                <p className="text-small text-on-rose">{check.reviewNote}</p>
              ) : null}
              {!verified && (check.status === "MISSING" || check.status === "REJECTED") ? (
                <DocumentUpload brandId={brand.id} check={check.check} label={check.label} />
              ) : null}
            </li>
          ))}
        </ul>
      </Card>
    </div>
  );
}
