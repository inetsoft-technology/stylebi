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
package inetsoft.report.composition.graph;

import inetsoft.graph.aesthetic.*;
import inetsoft.graph.data.DataSet;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.util.Catalog;

/**
 * VS shape frame strategy.
 *
 * @version 10.0
 * @author InetSoft Technology
 */
public class VSShapeFrameStrategy implements VSFrameStrategy {
   /**
    * Create an instance of VSShapeFrameStrategy.
    */
   public VSShapeFrameStrategy(ChartInfo info) {
      super();

      this.info = info;
   }

   /**
    * Get the AestheticRef to be visited in the specified ChartInfo.
    */
   @Override
   public AestheticRef getAestheticRef(ChartAggregateRef aggr) {
      AestheticRef ref = (aggr != null) ? aggr.getShapeField() :
         info.isMultiAesthetic() ? null : info.getShapeField();

      if(ref != null && ref.getVisualFrame() instanceof ShapeFrame) {
         return ref;
      }

      return null;
   }

   /**
    * Check if supports getting frame from ChartInfo.
    */
   @Override
   public boolean supportsGeneralFrame() {
      return info instanceof MergedChartInfo;
   }

   /**
    * Get the VisualFrame to be visited in the ChartInfo.
    */
   @Override
   public VisualFrame getGeneralFrame() {
      return info.getShapeFrame();
   }

   /**
    * Check if supports getting frame from chart aggregate ref.
    */
   @Override
   public boolean supportsFieldFrame() {
      return info.supportsShapeFieldFrame();
   }

   /**
    * Get the VisualFrame to be visited in the specified ChartAggregateRef.
    */
   @Override
   public VisualFrame getFieldFrame(ChartAggregateRef ref) {
      return ref.getShapeFrame();
   }

   /**
    * Get the summary VisualFrame to be visited in the specified
    * ChartAggregateRef.
    */
   @Override
   public VisualFrame getSummaryFrame(ChartAggregateRef ref) {
      return null;
   }

   /**
    * Create combined frames.
    */
   @Override
   public VisualFrame createCombinedFrame(String[] names, VisualFrame[] frames,
                                          boolean same, final boolean force)
   {
      final GShape[] shapes = new GShape[frames.length];

      for(int i = 0; i < frames.length; i++) {
         shapes[i] = ((StaticShapeFrame) frames[i]).getShape(null);
      }

      CategoricalShapeFrame frame = new CategoricalShapeFrame() {
         @Override
         public boolean isVisible() {
            return isForced() && getLegendSpec().isVisible() || super.isVisible();
         }

         @Override
         public boolean isKeyVisible() {
            return isForced() && getLegendSpec().isAuthorHidden() || super.isKeyVisible();
         }

         // one item in the default shape shows no legend
         private boolean isForced() {
            return force && (shapes.length > 1 ||
                             shapes.length == 1 && shapes[0] != GShape.FILLED_CIRCLE);
         }

         @Override
         public GShape getShape(DataSet data, String col, int row) {
            col = getField() == null ? GraphUtil.getOriginalCol(col) : col;
            return super.getShape(data, col, row);
         }
      };

      frame.getLegendSpec().setTitle(Catalog.getCatalog().getString("Measures"));
      frame.init(names, shapes);
      return frame;
   }

   private ChartInfo info;
}
