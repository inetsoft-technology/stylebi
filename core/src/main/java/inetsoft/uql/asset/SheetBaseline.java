/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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
package inetsoft.uql.asset;

import inetsoft.report.composition.RuntimeSheet;
import inetsoft.report.composition.WorksheetService;
import inetsoft.util.Tool;

import java.security.Principal;
import java.util.Date;

/**
 * The version of a stored sheet that a composer tab loaded: the {@code modified} and
 * {@code modifiedBy} stamp that {@link AbstractAssetEngine#setSheet} writes into the sheet on every
 * save. It is kept in the runtime sheet when the sheet is opened and after each save of the tab,
 * and is compared with the stamp of the stored sheet on the next save so that a save does not
 * silently overwrite a version that another tab (or user) saved in the meantime.
 * <p>
 * The stamp is used instead of the storage modification time or content digest because the
 * dependency maintenance (outer dependencies of dependent sheets, rename transforms) rewrites
 * stored sheets without going through {@code setSheet} and keeps the stamp of the sheet. It is
 * compared for equality only, so differing clocks of cluster nodes do not matter.
 */
public final class SheetBaseline {
   /**
    * The runtime sheet property holding the encoded baseline.
    */
   public static final String PROPERTY = "sheetBaseline";
   private static final long LIVE_WINDOW = 40000L;

   /**
    * @param modifiedBy the user name in any of the forms a sheet or an entry holds it. A viewsheet
    *                   writes the name byte encoded but reads it back as it is, a worksheet and an
    *                   entry hold it plain, so it is normalized by encoding it (the encoding is
    *                   idempotent).
    */
   private SheetBaseline(long modified, String modifiedBy) {
      this.modified = modified;
      this.modifiedBy = Tool.byteEncode(modifiedBy);
   }

   /**
    * Gets the baseline of a sheet.
    *
    * @return the baseline, or null if the sheet has never been saved by a user (a new sheet, or
    *         a legacy sheet without {@code modifiedBy} whose {@code modified} is the load time).
    */
   public static SheetBaseline of(AbstractSheet sheet) {
      if(sheet == null || sheet.getLastModifiedBy() == null) {
         return null;
      }

      return new SheetBaseline(sheet.getLastModified(), sheet.getLastModifiedBy());
   }

   /**
    * Gets the baseline an entry carries after {@code setSheet} stamped it.
    */
   private static SheetBaseline of(AssetEntry entry) {
      if(entry == null || entry.getModifiedDate() == null || entry.getModifiedUsername() == null) {
         return null;
      }

      return new SheetBaseline(entry.getModifiedDate().getTime(), entry.getModifiedUsername());
   }

   /**
    * Records the baseline of the stored sheet a runtime sheet was opened from.
    */
   public static void record(RuntimeSheet rs, AbstractSheet loaded) {
      store(rs, of(loaded));
   }

   /**
    * Records the version a successful save wrote. Must only be called after the save succeeded,
    * the entry is stamped before the sheet is written.
    *
    * @param saved the entry that was passed to the save.
    */
   public static void refresh(RuntimeSheet rs, AssetEntry saved) {
      store(rs, of(saved));
   }

   private static void store(RuntimeSheet rs, SheetBaseline baseline) {
      if(rs != null) {
         rs.setProperty(PROPERTY, baseline == null ? null : baseline.encode());
      }
   }

   /**
    * Makes the save that runs on this thread compare the stored sheet with the baseline of the
    * runtime sheet. Call {@link #clear()} in a finally block after the save.
    *
    * @param overwrite true if the user chose to overwrite a newer version, no check is made.
    */
   public static void expect(RuntimeSheet rs, boolean overwrite) {
      EXPECTED.remove();

      if(rs == null || overwrite || rs.getEntry() == null) {
         return;
      }

      SheetBaseline baseline = decode(rs.getProperty(PROPERTY));

      if(baseline != null) {
         EXPECTED.set(new Expectation(rs.getEntry().toIdentifier(), baseline));
      }
   }

   /**
    * Check if the user has the sheet open in a live runtime sheet already, that is, in
    * another composer window. A runtime sheet without a recent heartbeat does not count: it
    * is left behind by a reload or a closed tab until it times out.
    * A runtime sheet opened for viewing, such as a dashboard in the portal viewer, is not a
    * composer window and does not count.
    *
    * @param service the service holding the runtime sheets.
    * @param entry   the sheet that is about to be opened.
    * @param user    the user opening it.
    */
   public static boolean isOpenElsewhere(WorksheetService service, AssetEntry entry,
                                         Principal user)
   {
      if(service == null || entry == null || user == null) {
         return false;
      }

      for(RuntimeSheet rs : service.getRuntimeSheets(user)) {
         if(rs != null && !rs.isPreview() && !rs.isRuntime() && entry.equals(rs.getEntry()) &&
            !rs.isTimeout() && rs.isBeating(LIVE_WINDOW))
         {
            return true;
         }
      }

      return false;
   }

   public static void clear() {
      EXPECTED.remove();
   }

   /**
    * Gets the baseline that the save of the sheet with the identifier has to match.
    */
   static SheetBaseline expected(String identifier) {
      Expectation expectation = EXPECTED.get();

      return expectation != null && expectation.identifier.equals(identifier) ?
         expectation.baseline : null;
   }

   String encode() {
      return modified + "|" + (modifiedBy == null ? "" : modifiedBy);
   }

   static SheetBaseline decode(Object value) {
      if(!(value instanceof String str)) {
         return null;
      }

      int idx = str.indexOf('|');

      if(idx <= 0 || idx == str.length() - 1) {
         return null;
      }

      try {
         return new SheetBaseline(Long.parseLong(str.substring(0, idx)), str.substring(idx + 1));
      }
      catch(NumberFormatException ex) {
         return null;
      }
   }

   public Date getModified() {
      return new Date(modified);
   }

   public String getModifiedBy() {
      return Tool.byteDecode(modifiedBy);
   }

   @Override
   public boolean equals(Object obj) {
      return obj instanceof SheetBaseline other && modified == other.modified &&
         Tool.equals(modifiedBy, other.modifiedBy);
   }

   @Override
   public int hashCode() {
      return Long.hashCode(modified) * 31 + (modifiedBy == null ? 0 : modifiedBy.hashCode());
   }

   @Override
   public String toString() {
      return "SheetBaseline[" + encode() + "]";
   }

   private record Expectation(String identifier, SheetBaseline baseline) {
   }

   private static final ThreadLocal<Expectation> EXPECTED = new ThreadLocal<>();
   private final long modified;
   private final String modifiedBy;
}
