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
package inetsoft.web.binding.handler;

import inetsoft.report.TableDataPath;
import inetsoft.report.composition.VSTableLens;
import inetsoft.report.filter.CrossFilter;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.viewsheet.FormatInfo;
import inetsoft.uql.viewsheet.VSAggregateRef;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.uql.viewsheet.VSFormat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * The header-rename mechanism the real Composer UI uses (a double-click on a table or crosstab
 * header, typed text) is not a dedicated field: it is a {@code MESSAGE_FORMAT}-valued
 * {@link VSFormat} written onto the header's own {@link TableDataPath} inside the assembly's
 * {@link FormatInfo}. Extracted from {@code ComposerVSTableService}'s own private {@code
 * setAlias} (which now delegates here, so native Composer behavior is unchanged) so the external-service
 * {@code set_column_labels} write path can reuse the identical mechanism rather than a second,
 * drifting copy of it.
 *
 * <p>A sibling of {@link ClearTableHeaderAliasHandler}, which already lives in this package and
 * already does the reverse (removing a {@code MESSAGE_FORMAT} alias) via the same {@code
 * matchAgg}/{@code matchDim} matching this class's {@link #findHeaderPath} reuses.
 */
public class SetTableHeaderAliasHandler {
   /**
    * Writes {@code messageTxt} as a fixed {@code MESSAGE_FORMAT} override at {@code dataPath}.
    * {@code TableFormat} renders a {@code MESSAGE_FORMAT} cell by running the cell's raw value
    * through a {@code MessageFormat} built from this string — a literal with no {@code {0}}/
    * {@code {1}} placeholders (exactly what a header rename writes) comes back unchanged, so this
    * is a real, already-shipped reuse of the generic cell-formatting pipeline to force a fixed
    * replacement string onto one header cell, not a new rendering mechanism.
    *
    * <p>No escaping of {@code messageTxt} for {@code MessageFormat}'s own {@code {}/'} syntax —
    * matching native {@code ComposerVSTableService}'s existing (unescaped) behavior exactly,
    * including its latent issue with those characters. Not something to fix here as a side effect
    * of the external-service path reusing this code.
    */
   public static void setAlias(TableDataPath dataPath, FormatInfo formatInfo, String messageTxt) {
      VSCompositeFormat format = formatInfo.getFormat(dataPath);

      if(format == null) {
         format = new VSCompositeFormat();
      }
      else {
         format = format.clone();
      }

      VSFormat ufmt = format.getUserDefinedFormat();

      if(ufmt == null) {
         ufmt = new VSFormat();
         format.setUserDefinedFormat(ufmt);
      }

      ufmt.setFormatValue(VSFormat.MESSAGE_FORMAT);
      ufmt.setFormatExtentValue(messageTxt);

      formatInfo.setFormat(dataPath, format);
   }

   /**
    * {@code setAlias} plus the HEADER/GROUP_HEADER duality {@code changeColumnTitle} itself
    * writes defensively: a crosstab summary header cell's {@code TableDataPath} type flips
    * between {@code HEADER} and {@code GROUP_HEADER} depending on whether any group (row/col)
    * dimension is bound, and the two never exist on the same crosstab at once, so writing both is
    * cheap insurance against a drill/pivot changing which one is live.
    */
   public static void setAliasWithHeaderDuality(TableDataPath dataPath, FormatInfo formatInfo,
                                                String messageTxt)
   {
      setAlias(dataPath, formatInfo, messageTxt);

      if(dataPath.getType() == TableDataPath.GROUP_HEADER) {
         TableDataPath other = (TableDataPath) dataPath.clone();
         other.setType(TableDataPath.HEADER);
         setAlias(other, formatInfo, messageTxt);
      }
      else if(dataPath.getType() == TableDataPath.HEADER) {
         TableDataPath other = (TableDataPath) dataPath.clone();
         other.setType(TableDataPath.GROUP_HEADER);
         setAlias(other, formatInfo, messageTxt);
      }
   }

   /**
    * The missing link a name-based rename needs that a UI click already has for free: given the
    * live {@code DataRef} a shelf/column/index resolved to, scans the rendered lens's header
    * region and returns the first {@code TableDataPath} that is also this ref's header cell.
    * {@code null} if the rendered lens currently has no such cell (e.g. the column does not
    * render at all right now).
    *
    * <p>A crosstab's header region is an L-shape, not the {@code [0, getHeaderRowCount())} x
    * {@code [0, getHeaderColCount())} rectangle {@code HighlightDialogService.getFirstDataCell}
    * computes for a different purpose (the position of the first true *data* cell, a single
    * point — not a scan bound for every axis). When an aggregate shelf has no dimension bound on
    * the opposite axis (e.g. a crosstab with row dimensions but no column dimensions, laid out
    * side-by-side), its header cell renders inside a header *row* ({@code row <
    * getHeaderRowCount()}) but past the header *column* rectangle ({@code col >=
    * getHeaderColCount()}) — the "arm" of the L that the rectangle-only scan missed, which is why
    * an aggregate rename on exactly this common shape (1 row dimension, 0 column dimensions, 1+
    * aggregates) previously failed with "could not find" even though the column-identity
    * resolution itself succeeded. The mirrored arm (a header *column* extending past the header
    * *row* rectangle, for the transposed shape with no row dimension) is scanned symmetrically.
    *
    * @param colIndex the ref's position on its own shelf — a dimension header is addressed purely
    *                 positionally (its {@code "Cell [row,col]"} path segment), not by name, so
    *                 this must be the same index the caller resolved the ref with. Unused when
    *                 {@code dataRef} is an aggregate.
    * @param occurrence which of the measures sharing {@code dataRef}'s name this is, as {@link
    *                 #occurrence} counts it. Used only when {@code dataRef} is an aggregate.
    */
   public static TableDataPath findHeaderPath(VSTableLens lens, DataRef dataRef, int colIndex,
                                              int occurrence)
   {
      HeaderCell cell = findHeaderCell(lens, dataRef, colIndex, occurrence);
      return cell == null ? null : cell.path();
   }

   /**
    * {@link #findHeaderPath} plus the {@code (row, col)} coordinate the scan already finds
    * internally but previously discarded -- needed by a caller that must reach {@code
    * CrosstabVSAssemblyInfo.addHiddenColumn(int, XTable)}/{@code isColumnHidden}, which
    * take a raw lens column index, not a {@link TableDataPath}. A hidden dimension's header cell
    * resolves here exactly like any other bound column's: {@code VSTableLens.getTableDataPath}
    * delegates straight to the crosstab's {@code CrossFilterDataDescriptor}, whose {@code
    * getCellDataPath}/{@code getColDataPath} compute a cell's path purely from the crosstab's own
    * row/col header indexes and tuples -- with no reference anywhere to {@code
    * CrosstabVSAssemblyInfo.hiddenColumns} or any width/visibility state. "Hidden" only ever
    * overlays {@code getColumnWidth2} (zero width); it cannot change what {@code
    * getTableDataPath} returns for that column, so this scan locates a hidden column's header
    * cell the same way it locates a visible one's.
    */
   public static HeaderCell findHeaderCell(VSTableLens lens, DataRef dataRef, int colIndex,
                                           int occurrence)
   {
      List<HeaderCell> cells = findAllHeaderCells(lens, dataRef, colIndex, occurrence);
      return cells.isEmpty() ? null : cells.get(0);
   }

   /**
    * Every rendered column whose header cell matches {@code dataRef} -- {@link #findHeaderCell}
    * without the early return, de-duplicated to the first cell per lens column, in scan order
    * (so element 0 is {@link #findHeaderCell}'s own result). A crosstab aggregate renders once
    * per column-dimension value (side by side), and again for each grand total / subtotal
    * column, each a separate lens column; a caller that must act on "this field wherever it
    * renders" (hide/show) needs all of them. Stacked measures share one column, so there every
    * aggregate resolves to the same column.
    */
   public static List<HeaderCell> findHeaderCells(VSTableLens lens, DataRef dataRef,
                                                  int colIndex, int occurrence)
   {
      List<HeaderCell> distinct = new ArrayList<>();
      Set<Integer> cols = new HashSet<>();

      for(HeaderCell cell : findAllHeaderCells(lens, dataRef, colIndex, occurrence)) {
         if(cols.add(cell.col())) {
            distinct.add(cell);
         }
      }

      return distinct;
   }

   /**
    * Every distinct {@code TableDataPath} under which {@code dataRef}'s header renders, in scan
    * order (so element 0 is {@link #findHeaderPath}'s own result). A crosstab aggregate's header
    * is not one path: {@code CrossFilterDataDescriptor.getCellDataPath} embeds the row/column
    * tuple nesting level in it, so a stacked-measure crosstab renders "Sum(X)" under a different
    * path on every detail row, on each subtotal row and on the grand-total row, and a
    * side-by-side one does the same across its header-row cells. {@code VSFormatTableLens} looks
    * a format up by strict path equality, so a rename written at only one of them never reaches
    * the others. De-duplicated by path equality, not by lens column ({@link #findHeaderCells}
    * keys on the column, which collapses the stacked subtotal and detail rows that share one).
    */
   public static List<TableDataPath> findHeaderPaths(VSTableLens lens, DataRef dataRef,
                                                     int colIndex, int occurrence)
   {
      Set<TableDataPath> distinct = new LinkedHashSet<>();

      for(HeaderCell cell : findAllHeaderCells(lens, dataRef, colIndex, occurrence)) {
         distinct.add(cell.path());
      }

      return new ArrayList<>(distinct);
   }

   /**
    * The header paths a same-name copy shares with the first copy. When a crosstab has no
    * separate summary-header row/column (side-by-side measures with no column dimension), every
    * copy of a measure renders its header under the bare name -- the lens numbers the copies
    * with a {@code ".N"} suffix only in the body -- so {@link #findHeaderPaths} finds nothing for
    * occurrence {@code N > 0}. This returns the occurrence-0 paths in exactly that case, and an
    * empty list otherwise: for the first copy, for a dimension, and whenever any {@code ".N"}
    * header segment of this name renders (then a missing occurrence genuinely does not render).
    */
   public static List<TableDataPath> findSharedCopyHeaderPaths(VSTableLens lens, DataRef dataRef,
                                                               int occurrence)
   {
      if(occurrence <= 0 || !(dataRef instanceof VSAggregateRef aggregate)) {
         return new ArrayList<>();
      }

      String fullName = aggregate.getFullName();

      for(HeaderCell cell : headerRegionCells(lens)) {
         String segment = lastSegment(cell);

         if(ClearTableHeaderAliasHandler.isAggregateSegment(fullName, segment) &&
            duplicateNumber(fullName, segment) > 0)
         {
            return new ArrayList<>();
         }
      }

      return findHeaderPaths(lens, dataRef, 0, 0);
   }

   /**
    * Which of the measures that share one name {@code aggregates[index]} is: the number of
    * earlier entries with the same {@code getFullName()}. Two measures on one column with one
    * formula render under the same name, and the lens tells them apart only by a {@code ".N"}
    * suffix on the later ones, so a name alone cannot address the second one.
    *
    * @param aggregates the aggregates shelf, in binding order
    */
   public static int occurrence(List<? extends DataRef> aggregates, int index) {
      if(index < 0 || index >= aggregates.size() ||
         !(aggregates.get(index) instanceof VSAggregateRef ref))
      {
         return 0;
      }

      int occurrence = 0;

      for(int i = 0; i < index; i++) {
         if(aggregates.get(i) instanceof VSAggregateRef other &&
            Objects.equals(other.getFullName(), ref.getFullName()))
         {
            occurrence++;
         }
      }

      return occurrence;
   }

   /**
    * {@code rendered} (an aggregate's paths from {@link #findHeaderPaths}) plus the nesting
    * levels the lens does not render right now -- a subtotal level or grand total that is turned
    * on later, or a level collapsed by a drill -- so a rename written now still covers them.
    *
    * <p>An aggregate header path is {@code [optional grand-total marker][one dimension header
    * name per nesting level...][aggregate header]}. From the deepest rendered chain this adds
    * every shorter prefix (each subtotal level) and the grand-total variant, for the axis the
    * measure names run along ({@code sideBySide}: column tuples, otherwise row tuples). It can
    * only extend a chain it has seen: a level deeper than any rendered cell is unknown, and a
    * row/column dimension the lens skips (an unresolved header index) is not tracked.
    */
   public static List<TableDataPath> withUnrenderedLevels(List<TableDataPath> rendered,
                                                          boolean sideBySide)
   {
      Set<TableDataPath> all = new LinkedHashSet<>(rendered);
      TableDataPath deepest = null;

      for(TableDataPath path : rendered) {
         String[] segs = path.getPath();

         if(segs == null || segs.length < 2 || isGrandTotalMarker(segs[0]) ||
            path.getType() != TableDataPath.HEADER &&
            path.getType() != TableDataPath.GROUP_HEADER)
         {
            continue;
         }

         if(deepest == null || segs.length > deepest.getPath().length) {
            deepest = path;
         }
      }

      if(deepest == null) {
         return new ArrayList<>(all);
      }

      String[] segs = deepest.getPath();
      String agg = segs[segs.length - 1];

      for(int levels = 1; levels < segs.length - 1; levels++) {
         String[] shorter = Arrays.copyOf(segs, levels + 1);
         shorter[levels] = agg;
         all.add(variant(deepest, shorter));
      }

      String marker = sideBySide ? CrossFilter.COL_GRAND_TOTAL_HEADER
         : CrossFilter.ROW_GRAND_TOTAL_HEADER;
      all.add(variant(deepest, new String[] { marker, agg }));
      return new ArrayList<>(all);
   }

   private static boolean isGrandTotalMarker(String segment) {
      return CrossFilter.ROW_GRAND_TOTAL_HEADER.equals(segment) ||
         CrossFilter.COL_GRAND_TOTAL_HEADER.equals(segment);
   }

   private static TableDataPath variant(TableDataPath base, String[] segments) {
      return new TableDataPath(base.getLevel(), base.getType(), base.getDataType(), segments);
   }

   /**
    * The header cells that belong to {@code dataRef}, in scan order, over the L-shaped header
    * region ({@link #findHeaderPath}). A dimension is matched by position. An aggregate is
    * matched by the one rendered name that is its own: of every name the lens renders for it
    * (the full name, or the full name plus a {@code ".N"} duplicate suffix), ordered as the lens
    * numbers them, the {@code occurrence}-th. A name the ref does not own is never taken, so a
    * measure that renders under no name of its own yields no cell instead of borrowing the
    * first measure's.
    */
   private static List<HeaderCell> findAllHeaderCells(VSTableLens lens, DataRef dataRef,
                                                      int colIndex, int occurrence)
   {
      List<HeaderCell> cells = headerRegionCells(lens);
      List<HeaderCell> found = new ArrayList<>();

      if(dataRef instanceof VSAggregateRef aggregate) {
         String segment = aggregateSegment(cells, aggregate.getFullName(), occurrence);

         for(HeaderCell cell : cells) {
            if(segment != null && segment.equals(lastSegment(cell))) {
               found.add(cell);
            }
         }
      }
      else {
         for(HeaderCell cell : cells) {
            if(ClearTableHeaderAliasHandler.matchDim(dataRef, cell.path().getPath(), colIndex)) {
               found.add(cell);
            }
         }
      }

      return found;
   }

   private static String aggregateSegment(List<HeaderCell> cells, String fullName,
                                          int occurrence)
   {
      // Ordered by duplicate number, the bare name first: the order the lens numbers them in.
      Map<Integer, String> byNumber = new TreeMap<>();

      for(HeaderCell cell : cells) {
         String segment = lastSegment(cell);

         if(ClearTableHeaderAliasHandler.isAggregateSegment(fullName, segment)) {
            byNumber.put(duplicateNumber(fullName, segment), segment);
         }
      }

      List<String> segments = new ArrayList<>(byNumber.values());
      return occurrence >= 0 && occurrence < segments.size() ? segments.get(occurrence) : null;
   }

   private static int duplicateNumber(String fullName, String segment) {
      return segment.length() == fullName.length() ? 0
         : Integer.parseInt(segment.substring(fullName.length() + 1));
   }

   private static String lastSegment(HeaderCell cell) {
      String[] segments = cell.path().getPath();
      return segments[segments.length - 1];
   }

   /** Every cell with a non-empty path in the top arm, then the left arm, of the header L. */
   private static List<HeaderCell> headerRegionCells(VSTableLens lens) {
      int headerRows = lens.getHeaderRowCount();
      int headerCols = lens.getHeaderColCount();
      int colCount = lens.getColCount();
      int rowCount = lens.getRowCount();
      List<HeaderCell> cells = new ArrayList<>();

      // The top headerRows rows are header rows by definition, regardless of column --
      // side-by-side aggregate headers live here past the headerCols rectangle.
      int rowArmColBound = colCount < 0 ? headerCols : colCount;
      collectHeaderRegion(lens, 0, headerRows, 0, rowArmColBound, cells);

      // The left headerCols columns are header columns by definition, regardless of row --
      // the mirrored (non-side-by-side) summary header column lives here past the headerRows
      // rectangle. Rows already covered by the arm above are skipped.
      int colArmRowBound = rowCount < 0 ? headerRows : rowCount;
      collectHeaderRegion(lens, headerRows, colArmRowBound, 0, headerCols, cells);
      return cells;
   }

   private static void collectHeaderRegion(VSTableLens lens, int rowStart, int rowEnd,
                                           int colStart, int colEnd, List<HeaderCell> out)
   {
      for(int row = rowStart; row < rowEnd; row++) {
         for(int col = colStart; col < colEnd; col++) {
            TableDataPath path = lens.getTableDataPath(row, col);
            String[] segments = path == null ? null : path.getPath();

            if(segments != null && segments.length > 0) {
               out.add(new HeaderCell(path, row, col));
            }
         }
      }
   }

   /** {@code findHeaderCell}'s result: the header's {@code TableDataPath} plus where it was found. */
   public record HeaderCell(TableDataPath path, int row, int col) {}

   private SetTableHeaderAliasHandler() {
   }
}
