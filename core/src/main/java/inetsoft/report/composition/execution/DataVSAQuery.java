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
package inetsoft.report.composition.execution;

import inetsoft.report.StyleConstants;
import inetsoft.report.TableLens;
import inetsoft.report.composition.VSTableLens;
import inetsoft.report.internal.Util;
import inetsoft.report.internal.table.TableHighlightAttr;
import inetsoft.report.internal.table.TableHyperlinkAttr;
import inetsoft.report.lens.AttributeTableLens;
import inetsoft.report.style.TableStyle;
import inetsoft.report.style.XTableStyle;

import java.awt.Color;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.util.Catalog;
import inetsoft.util.Tool;
import inetsoft.util.css.CSSParameter;
import inetsoft.util.css.CSSTableStyle;
import inetsoft.web.vswizard.model.VSWizardConstants;

/**
 * DataVSAQuery, the data viewsheet assembly query.
 *
 * @version 8.5
 * @author InetSoft Technology Corp
 */
public abstract class DataVSAQuery extends VSAQuery {
   /**
    * Create a data viewsheet assembly query.
    * @param box the specified viewsheet sandbox.
    * @param detail <tt>true</tt> if show detail, <tt>false</tt> otherwise.
    * @param vname the specified viewsheet assembly to be processed.
    */
   public DataVSAQuery(ViewsheetSandbox box, String vname, boolean detail) {
      super(box, vname);

      this.detail = detail;
   }

   public static String getColumnLimitNotification() {
      return Tool.COLUMN_LIMIT_PREFIX + Catalog.getCatalog().getString(
         "common.limited.column", Util.getOrganizationMaxColumn())
         + Tool.COLUMN_LIMIT_SUFFIX;
   }

   /**
    * Check if this VSAQuery is for detail data.
    */
   @Override
   public boolean isDetail() {
      return detail;
   }

   /**
    * Get the default column selection.
    */
   public abstract ColumnSelection getDefaultColumnSelection() throws Exception;

   /**
    * Get the table.
    * @return the table of the query.
    */
   public abstract TableLens getTableLens() throws Exception;

   /**
    * Get the data.
    * @return the data of the query.
    */
   @Override
   public Object getData() throws Exception {
      return getTableLens();
   }

   /**
    * Get the view table lens. A view table lens is generated based on data
    * table lens, with table/style and format applied.
    * @param data the specified base table lens.
    * @return the viewsheet table lens.
    */
   protected VSTableLens getViewTableLens(TableLens data) throws Exception {
      final ViewsheetSandbox box = this.box;
      box.lockRead();

      try {
         boolean chart = getAssembly() instanceof ChartVSAssembly;
         boolean table = getAssembly() instanceof TableDataVSAssembly;
         TableLens base = data;

         // change from black to default border color
         if(table) {
            AttributeTableLens atbl = new AttributeTableLens(data);
            atbl.setRowBorderColor(VSAssemblyInfo.DEFAULT_BORDER_COLOR);
            atbl.setColBorderColor(VSAssemblyInfo.DEFAULT_BORDER_COLOR);
            data = atbl;
         }

         // for chart, we should not apply style or hyperlink
         if(table && !chart) {
            TableDataVSAssembly assembly = (TableDataVSAssembly) getAssembly();
            TableDataVSAssemblyInfo tinfo =
               (TableDataVSAssemblyInfo) assembly.getVSAssemblyInfo();
            String sname = tinfo.getTableStyle();
            String orgID = box != null && box.getAssetEntry() != null ? box.getAssetEntry().getOrgID() : null;
            TableStyle style = VSUtil.getTableStyle(sname, orgID);

            if(style != null) {
               style = (TableStyle) style.clone();

               // overlay the modern structure palette onto the cloned Default Style so it acts as a
               // default the user cell/column/row format still overrides; non-default styles untouched.
               // sname is the canonical (non-localized) style name, so the constant match is locale-safe
               VizContext ctx = VizContext.of(tinfo);

               if(style instanceof XTableStyle &&
                  TableDataVSAssemblyInfo.DEFAULT_STYLE.equals(sname) &&
                  ctx.modern)
               {
                  applyModernTableStructure((XTableStyle) style, ctx, data);
               }

               style.setTable(data);
               data = style;
            }
            else {
               VSCSSFormat cssFormat = tinfo.getFormat().getCSSFormat();
               VSCompositeFormat vsCompositeFormat = cssFormat.getVSCompositeFormat();
               CSSParameter sheetParam = null;

               if(vsCompositeFormat != null) {
                  FormatInfo formatInfo = vsCompositeFormat.getFormatInfo();

                  if(formatInfo != null) {
                     VSCompositeFormat sheetFormat = formatInfo.getFormat(VSAssemblyInfo.SHEETPATH);

                     if(sheetFormat != null) {
                        sheetParam = sheetFormat.getCSSFormat().getCSSParam();
                     }
                  }
               }

               TableStyle tablestyle = new CSSTableStyle(cssFormat.getCSSID(), cssFormat.getCSSType(),
                       cssFormat.getCSSClass(), data, null, sheetParam);
               tablestyle.setTable(data);
               data = tablestyle;
            }

            TableHyperlinkAttr tattr = tinfo.getHyperlinkAttr();

            if(tattr != null && !tattr.isNull()) {
               data = new VSHyperlinkTableLens(data, tattr);
            }
         }

         if(getAssembly() instanceof TableVSAssembly) {
            TableVSAssembly assembly = (TableVSAssembly) getAssembly();
            // apply column alias. The alias is not pushed to query for vs so
            // the data paths are correct
            AttributeTableLens atbl = new AttributeTableLens(data);
            ColumnSelection cols = assembly.getColumnSelection();
            boolean hasAlias = false;
            int actualIndex = -1;

            for(int i = 0; i < cols.getAttributeCount(); i++) {
               ColumnRef col = (ColumnRef) cols.getAttribute(i);

               if(col.isVisible()) {
                  actualIndex++;
               }

               if(col.getAlias() != null && col.getAlias().length() > 0 && col.isVisible()) {
                  atbl.setObject(0, actualIndex, col.getAlias());
                  hasAlias = true;
               }
            }

            if(hasAlias) {
               data = atbl;
            }
         }

         if(table) {
            TableDataVSAssembly assembly = (TableDataVSAssembly) getAssembly();
            Tool.localizeHeader(data, assembly.getInfo(), VSUtil.getLocalMap(
               box.getViewsheet(), assembly.getName()));
            FormatInfo info = assembly.getFormatInfo();

            if(info != null && !info.isEmpty() && vname != null &&
               !vname.startsWith(VSWizardConstants.TEMP_CROSSTAB_NAME))
            {
               data = new VSFormatTableLens(box, vname, data, !chart);
            }

            TableDataVSAssemblyInfo tinfo =
               (TableDataVSAssemblyInfo) assembly.getVSAssemblyInfo();
            TableHighlightAttr highlight = tinfo.getHighlightAttr();

            if(highlight != null && !highlight.isNull()) {
               highlight.replaceVariables(box.getAllVariables());
               highlight.setConditionTable(base);
               data = highlight.createFilter(data);
            }
         }

         VSTableLens lens = new VSTableLens(data);
         lens.setLinkVarTable(box.getAllVariables());
         lens.setLinkSelections(box.getSelections());
         return lens;
      }
      finally {
         box.unlockRead();
      }
   }

   /**
    * Overlay the modern gridline/header/total colors onto a cloned Default Style. The header-column
    * and trailer keys affect only crosstabs (plain tables have no header/trailer bands); body borders
    * fall through for the regions not set explicitly. Every value is a default the user format beats.
    */
   static void applyModernTableStructure(XTableStyle style, VizContext ctx, TableLens table) {
      Color gridline = VSTableStructureDefaults.tableGridline(ctx);
      Color separator = VSTableStructureDefaults.tableHeaderSeparator(ctx);
      style.put("body.rcolor", gridline);
      style.put("body.ccolor", gridline);
      style.put("header-row.rcolor", separator); // header→body horizontal rule, stronger for hierarchy
      style.put("header-row.ccolor", gridline);
      // crosstab row-header vertical rule, the one vertical line kept in light
      style.put("header-col.ccolor", VSTableStructureDefaults.tableRowHeaderRule(ctx));
      style.put("top-border.color", gridline);
      style.put("bottom-border.color", gridline);
      style.put("left-border.color", gridline);
      style.put("right-border.color", gridline);

      // light draws no vertical rules but the one between a crosstab's row labels and its data
      // (the header column's own border, which keeps its default style). The line style is
      // switched off, not the colour made transparent, so an export cannot draw it in black
      if(!VSTableStructureDefaults.tableHasVerticalRules(ctx)) {
         Integer none = StyleConstants.NO_BORDER;
         style.put("body.col-border", none);
         style.put("header-row.col-border", none);
         style.put("trailer-row.col-border", none);
         style.put("left-border.border", none);
         style.put("right-border.border", none);
         style.put("trailer-col.border", none);
      }
      // the rules between a band and the body are the border colors (bcolor) of the band; the shipped
      // style leaves them white, which is a harder line than the grid, so they take the separator
      style.put("header-row.bcolor", separator);
      // the rule between a crosstab's row labels and its data: quiet in light, the separator in dark
      style.put("header-col.bcolor", VSTableStructureDefaults.tableRowHeaderRule(ctx));
      style.put("trailer-row.bcolor", separator);
      style.put("trailer-col.bcolor", separator);
      style.put("header-row.background", VSTableStructureDefaults.tableHeaderBackground(ctx));
      style.put("header-row.foreground", VSTableStructureDefaults.headerForeground(ctx));
      style.put("header-col.background", VSTableStructureDefaults.tableHeaderBackground(ctx));
      style.put("header-col.foreground", VSTableStructureDefaults.headerForeground(ctx));
      style.put("trailer-row.background", VSTableStructureDefaults.tableTotalBackground(ctx));
      style.put("trailer-col.background", VSTableStructureDefaults.tableTotalBackground(ctx));

      // a total is told apart by weight as well as the tint: it takes the header's bold font, the
      // same size, so a density change moves both together. Nothing to copy when the shipped style
      // has no header font, and an author's own font still wins. Light only: dark totals keep
      // the shipped font
      Object headerFont = style.get("header-row.font");

      if(headerFont != null && !VSTableStructureDefaults.tableHasVerticalRules(ctx)) {
         style.put("trailer-row.font", headerFont);
         style.put("trailer-col.font", headerFont);
      }
      // lift band text off the dark total/subtotal fills (null in light = keep default dark-on-light)
      Color bandForeground = VSTableStructureDefaults.bandForeground(ctx);

      if(bandForeground != null) {
         style.put("trailer-row.foreground", bandForeground);
         style.put("trailer-col.foreground", bandForeground);
      }

      // dark mode also darkens the data-cell interior so light body text is legible; all null in
      // light/legacy, leaving the shipped body text (#404040), transparent body, and #F5F5F5 zebra.
      Color bodyForeground = VSTableStructureDefaults.bodyForeground(ctx);
      Color bodyBackground = VSTableStructureDefaults.bodyBackground(ctx);

      if(bodyForeground != null) {
         style.put("body.foreground", bodyForeground);
      }

      if(bodyBackground != null) {
         style.put("body.background", bodyBackground);
      }

      applyZebra(style, VSTableStructureDefaults.tableZebraBackground(ctx));
      applyModernGroupSubtotals(style, bandForeground, ctx, hasCrosstab(table));
   }

   /**
    * Recolor the shipped Default Style zebra stripe. The alternating-row background is a REGULAR
    * Specification (not a region), so it wins over body.background and must be recolored on the
    * spec itself. No-op when the color is null.
    */
   static void applyZebra(XTableStyle style, Color zebra) {
      if(zebra == null) {
         return;
      }

      for(int i = 0; i < style.getSpecificationCount(); i++) {
         XTableStyle.Specification spec = style.getSpecification(i);

         if(spec.getType() == XTableStyle.Specification.REGULAR) {
            spec.put("background", zebra);
         }
      }
   }

   /**
    * Whether this lens carries the crosstab the group-total specs match against. Resolved with the
    * same call XTableStyle.setTable() makes, off the same lens, so it answers exactly what the
    * matchers would see.
    */
   private static boolean hasCrosstab(TableLens table) {
      return table != null && Util.getCrosstab(table) != null;
   }

   /**
    * Prepend data-borne group-subtotal emphasis specs so interior crosstab subtotals get a distinct
    * background. Group-total specs must precede the shipped zebra spec (findSpec returns the first
    * match) so they win over alternating-row color on total cells. Levels 0-9 cover both axes; a
    * level past the header count self-guards (matchRowGroup/matchColGroup return false). Skipped
    * outright without a crosstab: the matchers return false for every cell there, and findSpec walks
    * the specs per cell per attribute, so the twenty would be scanned on every plain modern table
    * for nothing.
    */
   static void applyModernGroupSubtotals(XTableStyle style, Color foreground, VizContext ctx,
                                         boolean crosstab)
   {
      if(!crosstab) {
         return;
      }

      Color subtotal = VSTableStructureDefaults.tableSubtotalBackground(ctx);
      int pos = 0;

      for(int level = 0; level < 10; level++) {
         XTableStyle.Specification rowSpec = style.new Specification();
         rowSpec.setType(XTableStyle.Specification.ROW_GROUP_TOTAL);
         rowSpec.setIndex(level);
         rowSpec.put("background", subtotal);

         if(foreground != null) {
            rowSpec.put("foreground", foreground);
         }

         style.addSpecification(pos++, rowSpec);

         XTableStyle.Specification colSpec = style.new Specification();
         colSpec.setType(XTableStyle.Specification.COL_GROUP_TOTAL);
         colSpec.setIndex(level);
         colSpec.put("background", subtotal);

         if(foreground != null) {
            colSpec.put("foreground", foreground);
         }

         style.addSpecification(pos++, colSpec);
      }
   }

   /**
    * Get source table name.
    */
   protected String getSourceTable() {
      SourceInfo sinfo = ((DataVSAssembly) getAssembly()).getSourceInfo();

      return sinfo == null || sinfo.isEmpty() ? null : sinfo.getSource();
   }

   /**
    * Check if the groupinfo of the current vs assembly support pushdown.
    *
    * @param table       the binding table.
    * @param groupInfo   the groupinfo of current vs assembly.
    * @return
    */
   protected boolean isGroupSupportPushdown(TableAssembly table, AggregateInfo groupInfo) {
      if(groupInfo == null || groupInfo.isEmpty() || groupInfo.getGroupCount() == 0 ||
         !isSQLite(table))
      {
         return true;
      }

      for(int i = 0; i < groupInfo.getGroupCount(); i++) {
         GroupRef group = groupInfo.getGroup(i);
         String dtype = group.getDataType();

         if(XSchema.isDateType(dtype) || XSchema.BOOLEAN.equals(dtype)) {
            return false;
         }
      }

      return true;
   }

   /**
    * Check if the target table source is SQLite.
    */
   protected boolean isSQLite(TableAssembly table) {
      try {
         return Util.isSQLite(AssetUtil.getDataSource(table));
      }
      catch(Exception ignore) {
      }

      return false;
   }

   private boolean detail;
}
