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
package inetsoft.graph;

import com.inetsoft.build.tern.TernClass;
import com.inetsoft.build.tern.TernMethod;
import inetsoft.graph.aesthetic.*;
import inetsoft.graph.coord.Coordinate;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.element.GraphElement;
import inetsoft.graph.guide.form.GraphForm;
import inetsoft.graph.internal.GDefaults;
import inetsoft.graph.internal.GTool;
import inetsoft.graph.scale.Scale;
import inetsoft.util.CoreTool;
import inetsoft.util.MessageException;
import inetsoft.util.log.LogLevel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.Serializable;
import java.util.*;
import java.util.stream.Stream;

/**
 * An EGraph is a graph definition. A graph is constructed by
 * specifying the scales, coordinates, and aesthetics. If scale or coordinate
 * are not specified, a default will be created from the graph element
 * definition.
 *
 * @version 10.0
 * @author InetSoft Technology Corp
 */
@TernClass(url = "#cshid=EGraph")
public class EGraph implements Cloneable, Serializable {
   /**
    * Create an instance of EGraph.
    */
   public EGraph() {
      super();
      clear();
   }

   /**
    * Add a graph element to this graph. Element classes are defined in
    * inetsoft.graph.element package. At least one graph element must be
    * added to a graph.
    */
   @TernMethod(url = "#cshid=EGraphAddElement")
   public void addElement(GraphElement elem) {
      elems.add(elem);
   }

   /**
    * Get the specified graph element.
    */
   @TernMethod(url = "#cshid=EGraphGetElement")
   public GraphElement getElement(int idx) {
      return elems.get(idx);
   }

   /**
    * Get the number of graph elements defined in this graph.
    */
   @TernMethod(url = "#cshid=EGraphGetElementCount")
   public int getElementCount() {
      return elems.size();
   }

   /**
    * Remove the graph element at the specified position.
    */
   @TernMethod(url = "#cshid=EGraphRemoveElement")
   public void removeElement(int idx) {
      elems.remove(idx);
   }

   /**
    * Remove all graph elements.
    */
   @TernMethod(url = "#cshid=EGraphClearElements")
   public void clearElements() {
      elems.clear();
   }

   /**
    * Get GraphElements in a stream.
    */
   public Stream<GraphElement> stream() {
      return elems.stream();
   }

   /**
    * Set the coordinate to be used for this graph.
    */
   @TernMethod(url = "#cshid=EGraphSetCoordinate")
   public void setCoordinate(Coordinate coord) {
      this.coord = coord;

      if(coord != null) {
         Scale[] scales = coord.getScales();

         for(int i = 0; i < scales.length; i++) {
            String[] flds = scales[i].getFields();

            for(int j = 0; j < flds.length; j++) {
               setScale(flds[j], scales[i]);
            }
         }
      }
   }

   /**
    * Get the coordinate to be used for this graph. If the coordinate is not
    * explicitly set, a default coordinate will be created.
    */
   @TernMethod(url = "#cshid=EGraphGetCoordinate")
   public Coordinate getCoordinate() {
      return coord;
   }

   /**
    * Set the scale used for mapping values for a column.
    * @param col the column identifier of a dataset.
    * @param scale the scale applied to the column.
    */
   @TernMethod(url = "#cshid=EGraphSetScale")
   public void setScale(String col, Scale scale) {
      scalemap.put(col, scale);

      // make sure col is on the scale field list
      List<String> fields = Arrays.asList(scale.getFields());

      if(!fields.contains(col)) {
         fields = new ArrayList<>(fields);
         fields.add(col);
         scale.setFields(fields.toArray(new String[0]));
      }
   }

   /**
    * Get the scale used for mapping values for a column.
    * @param col the column identifier of a dataset.
    * @return scale the scale applied to the column.
    */
   @TernMethod(url = "#cshid=EGraphGetScale")
   public Scale getScale(String col) {
      if(scalemap.containsKey(col)) {
         return scalemap.get(col);
      }

      // @by jerry feature1369779450952, to perform a fuzzy search when
      // the exact name is not found (using "(col)")
      String partialName = "(" + col + ")";

      for(String key : scalemap.keySet()) {
         if(key.contains(partialName)) {
            return scalemap.get(key);
         }
      }

      return null;
   }

   /**
    * Add a form guide to this graph. Form classes are defined in
    * inetsoft.graph.guide.form package.
    */
   @TernMethod(url = "#cshid=EGraphAddForm")
   public void addForm(GraphForm form) {
      forms.add(form);
   }

   /**
    * Get the specified form guide.
    */
   @TernMethod(url = "#cshid=EGraphGetForm")
   public GraphForm getForm(int idx) {
      return forms.get(idx);
   }

   /**
    * Get the number of forms defined in this graph.
    */
   @TernMethod(url = "#cshid=EGraphGetFormCount")
   public int getFormCount() {
      return forms.size();
   }

   /**
    * Remove the form at the specified position.
    */
   @TernMethod(url = "#cshid=EGraphRemoveForm")
   public void removeForm(int idx) {
      forms.remove(idx);
   }

   /**
    * Remove all form guides.
    */
   @TernMethod(url = "#cshid=EGraphClearForms")
   public void clearForms() {
      forms.clear();
   }

   /**
    * Get the layout position option of the legends.
    */
   @TernMethod(url = "#cshid=EGraphGetLegendLayout")
   public int getLegendLayout() {
      return legendLayout;
   }

   /**
    * Set the layout position option for the legends.
    * @param option one of GraphConstants.TOP, LEFT, BOTTOM, RIGHT, IN_PLACE.
    */
   @TernMethod(url = "#cshid=EGraphSetLegendLayout")
   public void setLegendLayout(int option) {
      this.legendLayout = option;
   }

   /**
    * Get the strict cap on the legend size as a ratio of the graph size, 0 for the default cap.
    */
   public double getLegendMaxRatio() {
      return legendMaxRatio;
   }

   /**
    * Set a strict cap on the legend size as a ratio of the graph size, 0 for the default cap.
    */
   public void setLegendMaxRatio(double ratio) {
      this.legendMaxRatio = ratio;
   }

   /**
    * Get the alignment of the legends against the plot, 0 for the default layout. A top or bottom
    * row aligns horizontally (left, center, right), a left or right column vertically (top,
    * center, bottom).
    */
   public int getLegendAlignment() {
      return legendAlignment;
   }

   /**
    * Set the alignment of the legends against the plot.
    * @param alignment GraphConstants.LEFT_ALIGNMENT (start), CENTER_ALIGNMENT or RIGHT_ALIGNMENT
    *                  (end), or 0 for the default layout.
    */
   public void setLegendAlignment(int alignment) {
      this.legendAlignment = alignment;
   }

   /**
    * Check whether a stacked top or bottom legend lists its items in the order of the marks.
    */
   public boolean isLegendInMarkOrder() {
      return legendInMarkOrder;
   }

   /**
    * Set whether a stacked top or bottom legend lists its items in the order of the marks.
    */
   public void setLegendInMarkOrder(boolean inMarkOrder) {
      this.legendInMarkOrder = inMarkOrder;
   }

   /**
    * Get the gap after each entry of a top or bottom legend that sets its entries at their own
    * width, 0 for equal-width columns.
    */
   public int getLegendItemGap() {
      return legendItemGap;
   }

   /**
    * Set the gap after each entry of a top or bottom legend. A positive gap sets the entries at
    * their own width and wraps a row when the next entry does not fit; 0 keeps equal-width columns.
    * Side and in-place legends keep their columns.
    */
   public void setLegendItemGap(int gap) {
      this.legendItemGap = gap;
   }

   /**
    * Check whether numeric legend labels that would read the same, such as "2K" next to "2K",
    * are formatted at the step between the values shown.
    */
   public boolean isLegendDistinctLabels() {
      return legendDistinctLabels;
   }

   /**
    * Set whether numeric legend labels that would read the same, such as "2K" next to "2K",
    * are formatted at the step between the values shown.
    */
   public void setLegendDistinctLabels(boolean distinctLabels) {
      this.legendDistinctLabels = distinctLabels;
   }

   /**
    * Check whether a legend entry cut to fit ends in an ellipsis character instead of "..".
    */
   public boolean isLegendEllipsis() {
      return legendEllipsis;
   }

   /**
    * Set whether a legend entry cut to fit ends in an ellipsis character instead of "..".
    */
   public void setLegendEllipsis(boolean ellipsis) {
      this.legendEllipsis = ellipsis;
   }

   /**
    * Check whether a colour legend band paints its columns without antialiasing, so each column
    * covers whole pixels and neighbouring columns don't blend into a lighter band.
    */
   public boolean isLegendCrispBand() {
      return legendCrispBand;
   }

   /**
    * Set whether a colour legend band paints its columns without antialiasing, so each column
    * covers whole pixels and neighbouring columns don't blend into a lighter band.
    */
   public void setLegendCrispBand(boolean crispBand) {
      this.legendCrispBand = crispBand;
   }

   /**
    * Check whether a color legend entry for a Gantt milestone is drawn with the milestone's shape
    * instead of the plain square swatch.
    */
   public boolean isLegendMilestoneShape() {
      return legendMilestoneShape;
   }

   /**
    * Set whether a color legend entry for a Gantt milestone is drawn with the milestone's shape
    * instead of the plain square swatch.
    */
   public void setLegendMilestoneShape(boolean milestoneShape) {
      this.legendMilestoneShape = milestoneShape;
   }

   /**
    * Check whether legend symbols and colour bands draw opaque instead of at the alpha of their
    * element.
    */
   public boolean isLegendOpaque() {
      return legendOpaque;
   }

   /**
    * Check whether the legends use the modern spacing: 4px paddings, the extra GAP under the title
    * and above the items, the inset title bounds and border rect, the centred item label band.
    * False (the default) is the classic layout, which is also what a report chart gets.
    */
   public boolean isLegendModernSpacing() {
      return legendModernSpacing;
   }

   /**
    * Set whether the legends use the modern spacing.
    */
   public void setLegendModernSpacing(boolean modernSpacing) {
      this.legendModernSpacing = modernSpacing;
   }

   /**
    * Set whether legend symbols and colour bands draw opaque instead of at the alpha of their
    * element.
    */
   public void setLegendOpaque(boolean opaque) {
      this.legendOpaque = opaque;
   }

   /**
    * Get the space in pixels kept empty above the graph content.
    * @hidden
    */
   public double getTopInset() {
      return topInset;
   }

   /**
    * Set the space in pixels kept empty above the graph content.
    * @hidden
    */
   public void setTopInset(double topInset) {
      this.topInset = topInset;
   }

   /**
    * Check whether the y and y2 titles are laid out as a horizontal row above the plot
    * instead of a rotated strip beside it (honoured only by rectangular, non-2.5D coordinates).
    * @hidden
    */
   public boolean isYTitleLane() {
      return yTitleLane;
   }

   /**
    * Set whether the y and y2 titles are laid out as a horizontal row above the plot.
    * @hidden
    */
   public void setYTitleLane(boolean yTitleLane) {
      this.yTitleLane = yTitleLane;
   }

   /**
    * Get the gap in pixels between the y and y2 titles of a row above the plot.
    * @hidden
    */
   public int getYTitleLaneGap() {
      return yTitleLaneGap;
   }

   /**
    * Set the gap in pixels between the y and y2 titles of a row above the plot.
    * @hidden
    */
   public void setYTitleLaneGap(int yTitleLaneGap) {
      this.yTitleLaneGap = yTitleLaneGap;
   }

   /**
    * Get the minimum gap in pixels between the graph top and the top of the y title row
    * when the row may share the top inset band, 0 otherwise.
    * @hidden
    */
   public double getYTitleLaneTopGap() {
      return yTitleLaneTopGap;
   }

   /**
    * Set the minimum gap in pixels between the graph top and the top of the y title row.
    * @hidden
    */
   public void setYTitleLaneTopGap(double yTitleLaneTopGap) {
      this.yTitleLaneTopGap = yTitleLaneTopGap;
   }

   /**
    * Check whether horizontal and vertical grid lines and zero lines drawn as vector graphics
    * are moved onto device pixel centres, so a 1px line covers one pixel row instead of two.
    * @hidden
    */
   public boolean isGridLineSnap() {
      return gridLineSnap;
   }

   /**
    * Set whether horizontal and vertical grid lines and zero lines drawn as vector graphics
    * are moved onto device pixel centres.
    * @hidden
    */
   public void setGridLineSnap(boolean gridLineSnap) {
      this.gridLineSnap = gridLineSnap;
   }

   /**
    * Get the preferred width or height of the legends.
    */
   @TernMethod(url = "#cshid=EGraphGetLegendPreferredSize")
   public double getLegendPreferredSize() {
      return (legendPreferredSize == null) ? 0 : legendPreferredSize;
   }

   /**
    * Set the preferred size for the legends.
    */
   @TernMethod(url = "#cshid=EGraphSetLegendPreferredSize")
   public void setLegendPreferredSize(double preferredSize) {
      this.legendPreferredSize = preferredSize;
   }

   /**
    * Set the x title specification.
    */
   @TernMethod(url = "#cshid=EGraphSetXTitleSpec")
   public void setXTitleSpec(TitleSpec tspec) {
      this.xTitleSpec = tspec;
   }

   /**
    * Get the x title specification.
    */
   @TernMethod(url = "#cshid=EGraphGetXTitleSpec")
   public TitleSpec getXTitleSpec() {
      return xTitleSpec;
   }

   /**
    * Set the secondary x title specification.
    */
   @TernMethod(url = "#cshid=EGraphSetX2TitleSpec")
   public void setX2TitleSpec(TitleSpec tspec) {
      this.x2TitleSpec = tspec;
   }

   /**
    * Get the secondary x title specification.
    */
   @TernMethod(url = "#cshid=EGraphGetX2TitleSpec")
   public TitleSpec getX2TitleSpec() {
      return x2TitleSpec;
   }

   /**
    * Set the y title specification.
    */
   @TernMethod(url = "#cshid=EGraphSetYTitleSpec")
   public void setYTitleSpec(TitleSpec tspec) {
      this.yTitleSpec = tspec;
   }

   /**
    * Get the y title specification.
    */
   @TernMethod(url = "#cshid=EGraphGetYTitleSpec")
   public TitleSpec getYTitleSpec() {
      return yTitleSpec;
   }

   /**
    * Set the secondary y title specification.
    */
   @TernMethod(url = "#cshid=EGraphSetY2TitleSpec")
   public void setY2TitleSpec(TitleSpec tspec) {
      this.y2TitleSpec = tspec;
   }

   /**
    * Get the secondary y title specification.
    */
   @TernMethod(url = "#cshid=EGraphGetY2TitleSpec")
   public TitleSpec getY2TitleSpec() {
      return y2TitleSpec;
   }

   /**
    * Check if this is the inner most facet coordinate for scatter plot matrix.
    */
   @TernMethod
   public boolean isScatterMatrix() {
      return scatterMatrix;
   }

   /**
    * Set if this is the inner most facet coordinate for scatter plot matrix.
    * This means this is a facet graph, and the inner dimension of the facet is
    * actually the measure name, which is used with PairsDataSet to create a
    * crosstab of scatter plots.
    */
   @TernMethod
   public void setScatterMatrix(boolean flag) {
      this.scatterMatrix = flag;
   }

   /**
    * Get all aesthetic frames in the graph.
    */
   @TernMethod
   public VisualFrame[] getAllVisualFrames() {
      List<VisualFrame> all = new ArrayList<>();

      for(int i = 0; i < getElementCount(); i++) {
         GraphElement elem = getElement(i);
         VisualFrame[] frames = {
            elem.getColorFrame(), elem.getSizeFrame(), elem.getShapeFrame(),
            elem.getLineFrame(), elem.getTextureFrame()
         };

         for(VisualFrame frame : frames) {
            if(elem.supportsFrame(frame)) {
               all.add(frame);
            }
         }
      }

      return all.stream().filter(f -> f != null).toArray(VisualFrame[]::new);
   }

   /**
    * Get all aesthetic frames in the graph that are candidates for legend.
    */
   @TernMethod(url = "#cshid=EGraphGetVisualFrames")
   public VisualFrame[] getVisualFrames() {
      return getLegendFrames(false);
   }

   /**
    * Get the frames getVisualFrames() returns, as if the author had not hidden a color legend
    * (VisualFrame.isKeyVisible()). Same merging and order; no frame is changed.
    */
   public VisualFrame[] getKeyFrames() {
      return getLegendFrames(true);
   }

   /**
    * Choose the legend frames.
    * @param forKey true to choose by isKeyVisible() and leave each frame's legend frame as is,
    *               false to choose by isVisible() and link merged frames to their legend frame.
    */
   private VisualFrame[] getLegendFrames(boolean forKey) {
      // vector[frame, shared color frame] -> frame
      Map<Object, VisualFrame> vmap = new HashMap<>();
      Set<String> otherIds = new HashSet<>(); // non-color-frame
      List<VisualFrame> sharedColors = new ArrayList<>();
      // candidate legend frames of all elements, in element order. tracked by identity since
      // different elements may carry distinct but equal frames, each of which may still need
      // its own legend. equal frames are merged by vmap below. (76065)
      List<VisualFrame> candidates = new ArrayList<>();
      Set<VisualFrame> added = Collections.newSetFromMap(new IdentityHashMap<>());
      Map<Integer, Integer> frameElemIdx = new HashMap<>();

      for(int i = 0; i < getElementCount(); i++) {
         GraphElement elem = getElement(i);
         VisualFrame[] frames = elem.getVisualFrames();

         for(int j = 0; j < frames.length; j++) {
            if(frames[j] == null) {
               continue;
            }

            if(!forKey) {
               frames[j].setLegendFrame(null);
            }

            frames[j] = getGuideFrame(frames[j], forKey);
            frameElemIdx.put(System.identityHashCode(frames[j]), i);

            if(frames[j] == null || !(forKey ? frames[j].isKeyVisible() : frames[j].isVisible()) ||
               !elem.supportsFrame(frames[j]))
            {
               continue;
            }

            if(frames[j] instanceof CategoricalFrame || frames[j] instanceof StackedMeasuresFrame) {
               ColorFrame shared = elem.getSharedColorFrame(frames[j]);

               if(shared != null) {
                  sharedColors.add(getGuideFrame(shared, forKey));
               }

               if(!(frames[j] instanceof ColorFrame)) {
                  otherIds.add(frames[j].getShareId());
               }
            }

            if(added.add(frames[j])) {
               candidates.add(frames[j]);
            }
         }
      }

      // don't show legend if color is already painted by other legends. the frame is matched by
      // identity so that an equal color frame belonging to another element, which is not painted
      // by that legend, keeps its own legend. (76065)
      for(VisualFrame sharedColor : sharedColors) {
         if(sharedColor != null && otherIds.contains(sharedColor.getShareId())) {
            candidates.removeIf(frame -> frame == sharedColor);
         }
      }

      // all shared color frames have been collected at this point, so the legends can be
      // finalized. (72971)
      for(VisualFrame frame : candidates) {
         List<VisualFrame> key = new ArrayList<>();
         key.add(frame);
         VisualFrame sharedColor = null;

         for(VisualFrame shared : sharedColors) {
            if(shared != null && frame instanceof CategoricalFrame &&
               CoreTool.equals(frame.getShareId(), shared.getShareId()))
            {
               key.add(shared);
               sharedColor = shared;
            }
         }

         VisualFrame legend = vmap.get(key);

         if(legend == null) {
            vmap.put(key, frame);

            // @by jerry, fixed bug1354875598523, can be shared only when
            // the dataId equal
            if(!forKey && sharedColor != null && key.size() > 1) {
               sharedColor.setLegendFrame(frame);
            }
         }
         else if(!forKey) {
            frame.setLegendFrame(legend);
         }
      }

      List<VisualFrame> frames = new ArrayList<>(vmap.values());
      frames.sort(createComparator(frameElemIdx));

      // remove identical (===) frames (brushed & all) but allow equal frames
      // in case they share different colors
      for(int i = frames.size() - 1; i > 0; i--) {
         for(int j = i - 1; j >= 0; j--) {
            if(frames.get(j) == frames.get(i) || isIdenticalStackedMeasuresFrame(frames, j, i)) {
               frames.remove(i);
               break;
            }
            else if(isIdenticalStackedMeasuresFrame(frames, i, j)) {
               frames.remove(j);
               break;
            }
         }
      }

      return frames.toArray(new VisualFrame[0]);
   }

   /**
    * Create comparator to sort legend frames.
    */
   private static Comparator<VisualFrame> createComparator(Map<Integer, Integer> frameElemIdx) {
      return new Comparator<VisualFrame>() {
         @Override
         public int compare(VisualFrame frame1, VisualFrame frame2) {
            int val1 = rankType(frame1);
            int val2 = rankType(frame2);

            if(val1 < val2) {
               return -1;
            }
            else if(val1 > val2) {
               return 1;
            }

            String title1 = frame1.getTitle();
            String title2 = frame2.getTitle();
            int rc = title1.compareTo(title2);

            if(rc == 0) {
               // legend for stacked bar layout items in reverse order. this makes sure the
               // order for the frame is deterministic so the legend won't change randomly.
               rc = frameElemIdx.get(System.identityHashCode(frame1)).compareTo(
                  frameElemIdx.get(System.identityHashCode(frame2)));
            }

            return rc;
         }

         private int rankType(VisualFrame frame) {
            if(frame instanceof ColorFrame) {
               return 1;
            }
            else if(frame instanceof SizeFrame) {
               return 2;
            }
            else if(frame instanceof ShapeFrame) {
               return 3;
            }
            else if(frame instanceof TextureFrame) {
               return 4;
            }
            else if(frame instanceof LineFrame) {
               return 5;
            }
            else {
               throw new RuntimeException("Unsupported frame found: " + frame);
            }
         }
      };
   }

   /**
    * Get the frame a composite frame shows its legend with.
    * @param forKey true to take the guide the author hid when no part is visible.
    */
   private VisualFrame getGuideFrame(VisualFrame frame, boolean forKey) {
      while(frame instanceof CompositeVisualFrame) {
         CompositeVisualFrame composite = (CompositeVisualFrame) frame;
         frame = composite.getGuideFrame();

         for(int i = 0; forKey && frame == null && i < composite.getFrameCount(); i++) {
            if(composite.getFrame(i).isKeyVisible()) {
               frame = composite.getFrame(i);
            }
         }
      }

      return frame;
   }

   private boolean isIdenticalStackedMeasuresFrame(List<VisualFrame> frames, int i, int j) {
      if(frames.get(i) instanceof StackedMeasuresFrame) {
         StackedMeasuresFrame<?> stackedFrame = (StackedMeasuresFrame<?>) frames.get(i);
         VisualFrame defFrame = stackedFrame.getDefaultFrame();

         return defFrame != null && defFrame.getShareId().equals(frames.get(j).getShareId());
      }

      return false;
   }

   /**
    * Clear all settings and restore to the initial mode.
    */
   @TernMethod
   public void clear() {
      elems = new Vector<>();
      forms = new Vector<>();
      coord = null;
      graphCount = 0;
      scalemap = new HashMap<>();
      legendLayout = GraphConstants.RIGHT;
      legendPreferredSize = null;
      legendMaxRatio = 0;
      legendAlignment = 0;
      legendInMarkOrder = false;
      legendItemGap = 0;
      legendDistinctLabels = false;
      legendEllipsis = false;
      legendCrispBand = false;
      legendMilestoneShape = false;
      legendOpaque = false;
      legendModernSpacing = false;
      topInset = 0;
      yTitleLane = false;
      yTitleLaneGap = 0;
      yTitleLaneTopGap = 0;
      gridLineSnap = false;
      xTitleSpec = new TitleSpec();
      yTitleSpec = new TitleSpec();
      x2TitleSpec = new TitleSpec();
      y2TitleSpec = new TitleSpec();

      yTitleSpec.getTextSpec().setRotation(90);
      y2TitleSpec.getTextSpec().setRotation(90);
   }

   /**
    * Get the string presentation.
    */
   public String toString() {
      StringBuilder sb = new StringBuilder();
      sb.append("EGraph:");
      sb.append(super.toString());
      sb.append('\n');
      sb.append("elements:");
      sb.append('\n');
      sb.append('\t');
      sb.append(elems);
      sb.append('\n');
      sb.append("scales:");
      sb.append('\n');
      sb.append('\t');
      sb.append(scalemap);
      return sb.toString();
   }

   /**
    * Make a copy of this object.
    */
   @Override
   public Object clone() {
      try {
         EGraph graph = (EGraph) super.clone();

         if(coord != null) {
            graph.coord = (Coordinate) coord.clone(false);
         }

         if(elems != null) {
            graph.elems = CoreTool.deepCloneCollection(elems);
         }

         if(forms != null) {
            graph.forms = CoreTool.deepCloneCollection(forms);
         }

         if(scalemap != null) {
            graph.scalemap = CoreTool.deepCloneMap(scalemap);
         }

         return graph;
      }
      catch(Exception ex) {
         LOG.error("Failed to clone graph", ex);
      }

      return null;
   }

   /**
    * Create a geometry graph from coordinate and data set.
    */
   public GGraph createGGraph(Coordinate coord, DataSet data) {
      graphCount++;

      // if geometry graph count exceeds defined max count,
      // throw runtime exception to avoid out-of-memory
      if(graphCount > MAX_GGRAPH_COUNT) {
         throw new MessageException(GTool.getString(
            "viewer.viewsheet.chart.ggraphMax", MAX_GGRAPH_COUNT), LogLevel.WARN, false);
      }

      return new GGraph(this, coord, data);
   }

   private static final Logger LOG = LoggerFactory.getLogger(EGraph.class);
   private static int MAX_GGRAPH_COUNT;

   static {
      String mstr = GTool.getProperty("graph.ggraph.maxcount",
                                      GDefaults.MAX_GGRAPH_COUNT + "");
      try {
         MAX_GGRAPH_COUNT = Integer.parseInt(mstr);
      }
      catch(Exception ex) {
         LOG.warn("Invalid graph count setting: " + mstr, ex);
         MAX_GGRAPH_COUNT = GDefaults.MAX_GGRAPH_COUNT;
      }
   }

   private Vector<GraphElement> elems;
   private Vector<GraphForm> forms;
   private Coordinate coord;
   private Map<String, Scale> scalemap;
   private int legendLayout;
   private Double legendPreferredSize;
   private double legendMaxRatio;
   private int legendAlignment;
   private boolean legendInMarkOrder;
   private int legendItemGap;
   private boolean legendDistinctLabels;
   private boolean legendEllipsis;
   private boolean legendCrispBand;
   private boolean legendMilestoneShape;
   private boolean legendOpaque;
   private boolean legendModernSpacing;
   private double topInset;
   private boolean yTitleLane;
   private int yTitleLaneGap;
   private double yTitleLaneTopGap;
   private boolean gridLineSnap;
   private TitleSpec xTitleSpec;
   private TitleSpec yTitleSpec;
   private TitleSpec x2TitleSpec;
   private TitleSpec y2TitleSpec;
   private int graphCount = 0;
   private boolean scatterMatrix = false;
   private static final long serialVersionUID = 1L;
}
