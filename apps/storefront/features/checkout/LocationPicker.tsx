"use client";
/**
 * A small map with a draggable pin and "Use my location" (design S4). The pin's position is what
 * the backend checks for serviceability (STF-02). Map tiles come from OpenStreetMap.
 *
 * Feature: checkout. App: Storefront.
 */
import "leaflet/dist/leaflet.css";
import { useEffect, useRef, useState } from "react";
import type { Map as LeafletMap, Marker } from "leaflet";

/** A map position. */
export interface LatLng {
  readonly latitude: number;
  readonly longitude: number;
}

interface Props {
  readonly value: LatLng;
  readonly onChange: (value: LatLng) => void;
}

const PIN_SVG = `<svg xmlns="http://www.w3.org/2000/svg" width="36" height="44" viewBox="0 0 36 44"><path d="M18 43s15-14.2 15-25A15 15 0 0 0 3 18c0 10.8 15 25 15 25z" fill="currentColor" stroke="white" stroke-width="2"/><circle cx="18" cy="18" r="6" fill="white"/></svg>`;

/** The map. Leaflet loads in the browser only. */
export function LocationPicker({ value, onChange }: Props) {
  const container = useRef<HTMLDivElement>(null);
  const map = useRef<LeafletMap | undefined>(undefined);
  const marker = useRef<Marker | undefined>(undefined);
  const latest = useRef(onChange);
  const [locating, setLocating] = useState(false);
  const [locateError, setLocateError] = useState<string | undefined>();

  useEffect(() => {
    latest.current = onChange;
  }, [onChange]);

  useEffect(() => {
    let cancelled = false;
    void import("leaflet").then((L) => {
      if (cancelled || !container.current || map.current) return;
      const m = L.map(container.current, { zoomControl: false, attributionControl: true }).setView(
        [value.latitude, value.longitude],
        16,
      );
      L.tileLayer("https://tile.openstreetmap.org/{z}/{x}/{y}.png", {
        maxZoom: 19,
        attribution: "© OpenStreetMap",
      }).addTo(m);
      const icon = L.divIcon({
        html: PIN_SVG,
        className: "text-primary",
        iconSize: [36, 44],
        iconAnchor: [18, 43],
      });
      const pin = L.marker([value.latitude, value.longitude], { draggable: true, icon }).addTo(m);
      pin.on("dragend", () => {
        const p = pin.getLatLng();
        latest.current({ latitude: p.lat, longitude: p.lng });
      });
      m.on("click", (event) => {
        pin.setLatLng(event.latlng);
        latest.current({ latitude: event.latlng.lat, longitude: event.latlng.lng });
      });
      map.current = m;
      marker.current = pin;
    });
    return () => {
      cancelled = true;
      map.current?.remove();
      map.current = undefined;
    };
    // The map is created once; later moves go through the effect below.
  }, []);

  useEffect(() => {
    const pin = marker.current;
    if (!pin) return;
    const current = pin.getLatLng();
    if (current.lat !== value.latitude || current.lng !== value.longitude) {
      pin.setLatLng([value.latitude, value.longitude]);
      map.current?.panTo([value.latitude, value.longitude]);
    }
  }, [value]);

  const useMyLocation = () => {
    if (!("geolocation" in navigator)) {
      setLocateError("Your browser can't share its location. Please move the pin.");
      return;
    }
    setLocating(true);
    setLocateError(undefined);
    navigator.geolocation.getCurrentPosition(
      (position) => {
        setLocating(false);
        onChange({ latitude: position.coords.latitude, longitude: position.coords.longitude });
      },
      () => {
        setLocating(false);
        setLocateError("We couldn't get your location. Please move the pin.");
      },
      { enableHighAccuracy: true, timeout: 10000 },
    );
  };

  return (
    <div className="flex flex-col gap-gutter-sm">
      <div className="relative overflow-hidden rounded-button border border-outline">
        <div
          ref={container}
          className="h-48 w-full bg-surface-container-low"
          aria-label="Map: drag the pin to your door"
        />
        <button
          type="button"
          onClick={useMyLocation}
          className="absolute right-gutter-sm bottom-gutter-sm z-[400] inline-flex items-center gap-gutter-xs rounded-full border border-outline bg-surface-container-lowest px-gutter-md py-gutter-sm text-small shadow-whisper"
        >
          <svg aria-hidden="true" viewBox="0 0 24 24" className="h-4 w-4 fill-current">
            <path d="M12 8a4 4 0 1 0 0 8 4 4 0 0 0 0-8zm8.94 3A8.99 8.99 0 0 0 13 3.06V1h-2v2.06A8.99 8.99 0 0 0 3.06 11H1v2h2.06A8.99 8.99 0 0 0 11 20.94V23h2v-2.06A8.99 8.99 0 0 0 20.94 13H23v-2h-2.06zM12 19a7 7 0 1 1 0-14 7 7 0 0 1 0 14z" />
          </svg>
          {locating ? "Finding you…" : "Use my location"}
        </button>
      </div>
      {locateError && <p className="text-caption text-on-rose">{locateError}</p>}
    </div>
  );
}
