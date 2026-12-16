/**
 * The approvals screen (design O4): tabs "Stockists" and "Brands", the queue on the left with
 * "n of m checks" pills, and the selected application on the right with each document and its
 * approve and reject buttons.
 *
 * Feature: approvals. App: Ops console. Rules: IDN-02, IDN-04, CAT-02, OPS-01.
 */
import { Card, StatusBadge } from "@microstock/ui";
import Link from "next/link";
import { ApplicationDecision } from "./ApplicationDecision";
import { CheckCard } from "./CheckCard";
import type { Application, ApplicantKind } from "./model";

/** Props for {@link ApprovalsScreen}. */
export interface ApprovalsScreenProps {
  readonly kind: ApplicantKind;
  readonly queue: readonly Application[];
  readonly selected?: Application;
  readonly counts: Record<ApplicantKind, number>;
  readonly loadError?: string;
}

const tabs: readonly { kind: ApplicantKind; label: string }[] = [
  { kind: "stockists", label: "Stockists" },
  { kind: "brands", label: "Brands" },
];

const statusLabels: Record<string, string> = {
  APPROVED: "Active stockist",
  VERIFIED: "Verified brand",
  REJECTED: "Rejected",
  SUSPENDED: "Suspended",
};

function progressPill(application: Application) {
  const complete = application.approvedChecks === application.totalChecks;
  return (
    <StatusBadge
      status={complete ? "delivered" : "packing"}
      label={`${application.approvedChecks} of ${application.totalChecks} checks`}
    />
  );
}

/** The whole approvals screen. */
export function ApprovalsScreen({ kind, queue, selected, counts, loadError }: ApprovalsScreenProps) {
  return (
    <main className="grid min-h-screen grid-cols-1 lg:grid-cols-[22rem_1fr]">
      <section aria-label="Queue" className="flex flex-col gap-gutter-lg border-r border-outline p-gutter-xl">
        <h1 className="text-title">Approvals</h1>
        <div
          role="tablist"
          className="flex gap-gutter-xs rounded-button bg-surface-container-low p-gutter-xs"
        >
          {tabs.map((tab) => (
            <Link
              key={tab.kind}
              role="tab"
              aria-selected={tab.kind === kind}
              href={`/approvals?tab=${tab.kind}`}
              className="flex-1 rounded-sm py-gutter-sm text-center text-small aria-selected:bg-surface-container-lowest aria-selected:font-semibold aria-selected:shadow-whisper"
            >
              {tab.label} ({counts[tab.kind]})
            </Link>
          ))}
        </div>
        {loadError ? (
          <p role="alert" className="text-small text-on-rose">
            {loadError}
          </p>
        ) : null}
        {queue.length === 0 && !loadError ? (
          <p className="text-small text-on-surface-variant">Nothing waiting. New applications appear here.</p>
        ) : null}
        <ul className="flex flex-col gap-gutter-sm">
          {queue.map((application) => (
            <li key={application.id}>
              <Link
                href={`/approvals?tab=${kind}&id=${application.id}`}
                aria-current={application.id === selected?.id ? "true" : undefined}
                className="flex flex-col gap-gutter-sm rounded-card border border-outline bg-surface-container-lowest p-gutter-lg aria-[current=true]:border-primary aria-[current=true]:bg-primary-tint"
              >
                <span className="text-body font-semibold">{application.name}</span>
                <span className="text-small text-on-surface-variant">{application.subtitle}</span>
                {progressPill(application)}
              </Link>
            </li>
          ))}
        </ul>
      </section>
      <section aria-label="Application" className="flex flex-col gap-gutter-xl p-gutter-xl md:p-desktop-pad">
        {selected ? <Review application={selected} /> : <EmptyReview />}
      </section>
    </main>
  );
}

function EmptyReview() {
  return <p className="text-body text-on-surface-variant">Choose an application from the queue.</p>;
}

function Review({ application }: { readonly application: Application }) {
  const allUploaded = application.checks.every((c) => c.status !== "MISSING");
  const reviewable = application.status === "APPLIED" || application.status === "PENDING";
  return (
    <>
      <header className="flex flex-wrap items-start justify-between gap-gutter-lg">
        <div className="flex flex-col gap-gutter-xs">
          <h2 className="text-title">{application.name}</h2>
          <p className="text-small text-on-surface-variant">
            {application.subtitle} ·{" "}
            {allUploaded
              ? `All ${application.totalChecks} documents uploaded`
              : `${application.checks.filter((c) => c.status !== "MISSING").length} of ${application.totalChecks} documents uploaded`}
          </p>
          {application.statusReason ? (
            <p className="text-small text-on-surface-variant">Last decision: {application.statusReason}</p>
          ) : null}
        </div>
        {reviewable ? (
          <ApplicationDecision
            kind={application.kind}
            applicantId={application.id}
            canApprove={application.canApprove}
          />
        ) : (
          <StatusBadge
            status={
              application.status === "APPROVED" || application.status === "VERIFIED" ? "delivered" : "failed"
            }
            label={statusLabels[application.status] ?? application.status}
          />
        )}
      </header>
      <Card>
        <h3 className="text-heading mb-gutter-md">Compare the documents with</h3>
        <dl className="grid grid-cols-1 gap-x-gutter-xl gap-y-gutter-sm text-small md:grid-cols-[10rem_1fr]">
          {application.facts.map((fact) => (
            <div key={fact.label} className="contents">
              <dt className="text-on-surface-variant">{fact.label}</dt>
              <dd>{fact.value}</dd>
            </div>
          ))}
        </dl>
      </Card>
      <div className="grid grid-cols-1 gap-gutter-lg sm:grid-cols-2 xl:grid-cols-3">
        {application.checks.map((item) => (
          // Keyed by status so the card resets (closes the reason field) after a decision.
          <CheckCard
            key={`${item.check}-${item.status}`}
            kind={application.kind}
            applicantId={application.id}
            item={item}
            reviewable={reviewable}
          />
        ))}
      </div>
    </>
  );
}
