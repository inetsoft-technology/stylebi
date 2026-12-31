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
package inetsoft.web.viewsheet.service;

import inetsoft.report.io.viewsheet.AbstractVSExporter;
import inetsoft.report.io.viewsheet.KpiCardDrawing;
import inetsoft.uql.VariableTable;
import inetsoft.uql.viewsheet.FileFormatInfo;
import inetsoft.uql.viewsheet.TextVSAssembly;
import inetsoft.uql.viewsheet.internal.VSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSObjectChromeDefaults;

import java.awt.Color;
import java.awt.Insets;

/**
 * Class used to export Excel files.
 */
public abstract class ExcelVSExporter extends AbstractVSExporter {
   @Override
   public int getFileFormatType() {
      return FileFormatInfo.EXPORT_TYPE_EXCEL;
   }

   public abstract void setExcelToCSV(boolean excel);

   public void setExportAllTabbedTables(boolean exportAllTabbedTables) {
      this.exportAllTabbedTables = exportAllTabbedTables;
   }

   public boolean isExportAllTabbedTables() {
      return exportAllTabbedTables;
   }

   /**
    * A spreadsheet has no page to paint. Both Excel exporters extend this class, so this one
    * override covers them.
    */
   @Override
   protected boolean paintsPageBackground() {
      return false;
   }

   /**
    * A spreadsheet's rows are a fixed grid, so both Excel exporters keep the grid at the card.
    */
   @Override
   protected boolean insetsTableCard() {
      return false;
   }

   /**
    * A cell has no translucency and no page behind it, so the card tint is swapped.
    */
   @Override
   protected boolean substitutesCardTint() {
      return true;
   }

   @Override
   protected Color cardTintSubstitute(VSAssemblyInfo info) {
      return VSObjectChromeDefaults.excelCardFill(info);
   }

   /**
    * A cell shows nothing behind a picture, so the card brings an opaque fill.
    */
   @Override
   protected KpiCardDrawing getCardDrawing(TextVSAssembly card, VariableTable vars) {
      return KpiCardDrawing.opaque(card, vars);
   }

   @Override
   protected boolean drawsCards() {
      return true;
   }

   @Override
   protected void drawCard(KpiCardDrawing card) {
      writeTitleImage(card.info(), card.box(), card.toImage(RICH_TITLE_IMAGE_SCALE),
                      new Insets(0, 0, 0, 0), card.alt(), false);
   }

   private boolean exportAllTabbedTables;
}
