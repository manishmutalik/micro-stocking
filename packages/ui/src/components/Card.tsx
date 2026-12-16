/**
 * Card: white surface on ivory, 1px outline, 16px radius, 20px padding, no heavy shadow.
 * Module: packages/ui.
 */
import type { HTMLAttributes } from "react";

/** A content card. */
export function Card({ className = "", ...props }: HTMLAttributes<HTMLDivElement>) {
  return (
    <div
      className={`bg-surface-container-lowest border border-outline rounded-card p-card-pad ${className}`}
      {...props}
    />
  );
}
