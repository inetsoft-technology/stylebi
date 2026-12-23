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

import inetsoft.report.CellBinding;
import inetsoft.report.TableCellBinding;
import inetsoft.report.TableLayout;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitle;

import java.awt.Dimension;

/**
 * The four kinds of table that can show a rich title, on the data of a chart.
 */
public enum RichTitleTable {
   TABLE, EMBEDDED, CROSSTAB, FREEHAND;

   /**
    * Adds a modern marked table to the chart's sheet.
    * @param title the rich title, or null for a plain one.
    */
   public TableDataVSAssembly add(ChartVSAssembly chart, String name, RichTitle title) {
      Viewsheet vs = chart.getViewsheet();
      SourceInfo source = new SourceInfo(SourceInfo.ASSET, null, chart.getTableName());
      ColumnSelection columns = (ColumnSelection)
         ((TableAssembly) vs.getBaseWorksheet().getAssembly(chart.getTableName()))
            .getColumnSelection(true).clone();
      TableDataVSAssembly table = create(vs, name, source, columns);
      TableDataVSAssemblyInfo info = table.getTableDataVSAssemblyInfo();
      info.setPixelSize(new Dimension(400, 300));
      info.setVizMark(VizMark.MODERN_LIGHT);
      table.initDefaultFormat();
      info.setRichTitle(title);
      vs.addAssembly(table);
      return table;
   }

   /**
    * @return a table of the kind on the source.
    */
   public TableDataVSAssembly create(Viewsheet vs, String name, SourceInfo source,
                                     ColumnSelection columns)
   {
      switch(this) {
      case CROSSTAB:
         CrosstabVSAssembly crosstab = new CrosstabVSAssembly(vs, name);
         crosstab.setSourceInfo(source);
         VSCrosstabInfo cinfo = new VSCrosstabInfo();
         VSDimensionRef dimension =
            new VSDimensionRef(new ColumnRef(new AttributeRef(null, column(columns, 0))));
         dimension.setGroupColumnValue(column(columns, 0));
         VSAggregateRef aggregate = new VSAggregateRef();
         aggregate.setColumnValue(column(columns, columns.getAttributeCount() - 1));
         aggregate.setFormulaValue("Sum");
         cinfo.setDesignRowHeaders(new DataRef[] { dimension });
         cinfo.setDesignAggregates(new DataRef[] { aggregate });
         crosstab.setVSCrosstabInfo(cinfo);
         return crosstab;
      case FREEHAND:
         CalcTableVSAssembly calc = new CalcTableVSAssembly(vs, name);
         calc.setSourceInfo(source);
         TableLayout layout = VSLayoutTool.createDefaultLayout();
         TableCellBinding cell = new TableCellBinding(
            CellBinding.BIND_FORMULA, "toList(data['" + column(columns, 0) + "'])");
         cell.setExpansion(TableCellBinding.EXPAND_V);
         layout.setCellBinding(1, 0, cell);
         ((CalcTableVSAssemblyInfo) calc.getInfo()).setTableLayout(layout);
         return calc;
      default:
         TableVSAssembly table = this == EMBEDDED ? new EmbeddedTableVSAssembly(vs, name) :
            new TableVSAssembly(vs, name);
         table.setSourceInfo(source);
         table.setColumnSelection(columns);
         return table;
      }
   }

   private static String column(ColumnSelection columns, int index) {
      return columns.getAttribute(index).getName();
   }
}
