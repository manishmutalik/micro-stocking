// StatusBadge always shows a word and uses the fixed status colour (STF-06).
import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { StatusBadge } from "../src/index.ts";

describe("StatusBadge", () => {
  it("shows the label with the status colour", () => {
    render(<StatusBadge status="delivered" label="Delivered" />);
    const pill = screen.getByText("Delivered");
    expect(pill.className).toContain("bg-sage-tint");
    expect(pill.className).toContain("text-on-sage");
  });
});
