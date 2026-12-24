/*
 * This file is part of StyleBI.
 * Copyright (C) 2026  InetSoft Technology
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
/**
 * Feature #85352: the host page's theme attribute on an embedded element or viewer. Light and
 * dark are accepted ignoring case; anything else is ignored and the dashboard is followed. The
 * value is passed in the open request and stamped on the runtime copy by the server.
 */
export type EmbedThemeValue = "light" | "dark";

export const EMBED_THEME_CLASSIC_WARNING =
   "inetsoft element: theme ignored; the dashboard has no modern look; modernize it to use theme.";
export const EMBED_THEME_RUNTIME_ID_WARNING =
   "inetsoft element: theme ignored; theme is ignored for an element attached to an open runtime.";

/**
 * Host attribute set once the theme is known to be ignored for this element (classic dashboard,
 * attached runtime). The dark-surface attribute rule excludes it, so the element looks exactly as
 * it does without a theme attribute. Cleared whenever the theme attribute changes.
 */
export const EMBED_THEME_IGNORED_ATTR = "theme-ignored";

export function markEmbedThemeIgnored(host: HTMLElement, ignored: boolean): void {
   if(!host || typeof host.setAttribute !== "function") {
      return;
   }

   if(ignored) {
      host.setAttribute(EMBED_THEME_IGNORED_ATTR, "");
   }
   else {
      host.removeAttribute(EMBED_THEME_IGNORED_ATTR);
   }
}

export function embedThemeInvalidWarning(value: string): string {
   return "inetsoft element: theme=\"" + value + "\" is not supported; use \"light\" or " +
      "\"dark\". Following the dashboard.";
}

/** "light" or "dark" for a supported value (any case), otherwise null. */
export function parseEmbedTheme(value: string): EmbedThemeValue | null {
   const lower = typeof value === "string" ? value.trim().toLowerCase() : null;
   return lower === "light" || lower === "dark" ? lower : null;
}

/**
 * The theme attribute of one element. An absent or empty attribute is no attribute; an
 * unsupported value warns once when it is set and then follows the dashboard.
 */
export class EmbedTheme {
   private raw: string = null;

   /** The valid theme to send in the open request, or null. */
   get value(): EmbedThemeValue | null {
      return parseEmbedTheme(this.raw);
   }

   /** Whether the host asked for something at all (valid or not). */
   get present(): boolean {
      return this.raw != null && this.raw.trim() !== "";
   }

   /** Sets the attribute value; returns true when the effective theme changed. */
   set(raw: string, host?: HTMLElement): boolean {
      const before = this.value;
      this.raw = raw;

      if(this.present && this.value == null) {
         console.warn(embedThemeInvalidWarning(raw));
      }

      const changed = before !== this.value;

      if(changed) {
         markEmbedThemeIgnored(host, false);
      }

      return changed;
   }

   warnRuntimeId(host?: HTMLElement): void {
      if(this.present) {
         markEmbedThemeIgnored(host, true);
         console.warn(EMBED_THEME_RUNTIME_ID_WARNING);
      }
   }

   warnClassic(host?: HTMLElement): void {
      markEmbedThemeIgnored(host, true);
      console.warn(EMBED_THEME_CLASSIC_WARNING);
   }
}
