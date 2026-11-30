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
package inetsoft.report.lens;

import inetsoft.report.*;
import inetsoft.report.composition.execution.PostProcessor;
import inetsoft.report.internal.Util;
import inetsoft.report.internal.table.BinaryTableDataPath;
import inetsoft.report.internal.table.CancellableTableLens;
import inetsoft.uql.XMetaInfo;
import inetsoft.uql.XTable;
import inetsoft.uql.util.TableLoadException;
import inetsoft.util.Tool;
import inetsoft.util.UserMessage;
import inetsoft.util.stall.LockStallException;
import inetsoft.util.swap.DataUnavailable;
import inetsoft.util.swap.SwapFileReadException;
import inetsoft.util.swap.SwapReadInterruptedException;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * TableLens that receives the joined rows from the scanner threads.
 */
abstract class JoinTable extends PagedTableLens {
   /**
    * Creates a new instance of JoinTable.
    *
    * @param leftTable            the left-hand table to join.
    * @param rightTable           the right-hand table to join.
    * @param leftCols             the indices of the join columns in the left-hand table.
    * @param rightCols            the indices of the join columns in the right-hand
    *                             table.
    * @param joinType             the type of join to use.
    * @param includeRightJoinCols <code>true</code> if the join columns from
    *                             the right-hand table should be included in
    *                             the joined table.
    */
   public JoinTable(TableLens leftTable, TableLens rightTable,
                    int[] leftCols, int[] rightCols, int joinType,
                    boolean includeRightJoinCols, int maxRows)
   {
      setTypes(new Class[]{ Integer.class, Integer.class });

      // sanity checks. a failed check leaves an empty, completed table, and the subclasses
      // must not start their scanners on it (see isInvalid())
      if(leftCols.length != rightCols.length) {
         LOG.error("Join columns don't match");
         invalidate();
         return;
      }

      if(leftCols.length == 0) {
         LOG.warn("No join columns specified");
         invalidate();
         return;
      }

      for(int leftCol : leftCols) {
         if(leftCol < 0 || leftCol >= leftTable.getColCount()) {
            LOG.error("Invalid join column in left-hand table");
            invalidate();
            return;
         }
      }

      for(int rightCol : rightCols) {
         if(rightCol < 0 || rightCol >= rightTable.getColCount()) {
            LOG.error("Invalid join column in right-hand table");
            invalidate();
            return;
         }
      }

      try {
         this.leftTable = leftTable;
         this.rightTable = rightTable;
         this.joinType = joinType;
         this.includeRightJoinCols = includeRightJoinCols;
         this.rightCols = rightCols;
         this.csensitive = Tool.isCaseSensitive();
         this.maxRows = maxRows;

         int headerRows = Math.min(leftTable.getHeaderRowCount(),
                                   rightTable.getHeaderRowCount());

         for(int i = 0; i < headerRows && leftTable.moreRows(i) && rightTable.moreRows(i); i++) {
            // header rows do not count against the join.table.maxrows limit
            addRow(i, i);
         }

         flushPending();
         this.headerRowCount = headerRows;
      }
      catch(Error | RuntimeException exc) {
         complete();
         throw exc;
      }
      catch(Exception exc) {
         complete();
         throw new RuntimeException(exc);
      }

      int rcols = rightTable.getColCount();
      rightColMap = new int[includeRightJoinCols ? rcols : rcols - rightCols.length];

      for(int i = 0, c = 0; c < rcols; c++) {
         if(!includeRightJoinCols) {
            boolean ignore = false;

            for(int rightCol : rightCols) {
               if(c == rightCol) {
                  ignore = true;
                  break;
               }
            }

            if(!ignore) {
               rightColMap[i++] = c;
            }
         }
         else {
            rightColMap[i++] = c;
         }
      }

      // an input that can reach a script is computed here to the end, while this thread is
      // the only one that can see the join: a worker computing it later needs the script
      // engine lock, which a script thread reading the join may hold while it waits for the
      // worker's rows (bug #77273). Other inputs keep streaming from the workers
      leftTable.moreRows(PostProcessor.canReachScript(leftTable) ? XTable.EOT : 10000);
      rightTable.moreRows(PostProcessor.canReachScript(rightTable) ? XTable.EOT : 10000);
   }

   private void invalidate() {
      invalid = true;
      complete();
   }

   /**
    * Check if the join arguments failed the sanity checks of the constructor. The table is
    * then empty and complete, and a subclass constructor must return without creating or
    * starting its join threads.
    */
   protected final boolean isInvalid() {
      return invalid;
   }

   /**
    * Return the number of rows on the top of the table to be treated
    * as header rows.
    *
    * @return number of header rows.
    */
   @Override
   public int getHeaderRowCount() {
      return headerRowCount;
   }

   /**
    * Cancel the lens and running queries if supported
    */
   public void cancel() {
      // cancelJoin() completes a running join with the rows so far, so it is cancelled
      // whatever its bases report: a complete base is not cancelled, and must not make the
      // partial join look whole to a cache (bug #78135). a complete join stays not cancelled
      boolean running = !delegate.isCompleted();

      if(running) {
         // set before cancelJoin() stops the workers, which wakes the readers: a reader that
         // finds no more rows sees the cancel (bug #78200). if no worker was running the
         // flag goes back, a reader may see it set in between: a very short window
         boolean wasCancelled = cancelled;
         cancelled = true;
         cancelled = cancelJoin() || wasCancelled;
      }

      if(leftTable instanceof CancellableTableLens) {
         ((CancellableTableLens) leftTable).cancel();
         cancelled = cancelled || ((CancellableTableLens) leftTable).isCancelled();
      }

      if(rightTable instanceof CancellableTableLens) {
         ((CancellableTableLens) rightTable).cancel();
         cancelled = cancelled || ((CancellableTableLens) rightTable).isCancelled();
      }

      if(cancelled) {
         complete();
      }
   }

   /**
    * Check the TableLens to see if it is cancelled.
    */
   public boolean isCancelled() {
      return cancelled;
   }

   /**
    * Check if a script timeout or cancel interrupted a swap read of a base table as the
    * tables were joined, so every read fails (bug #78100).
    */
   boolean isStopped() {
      return baseFailure instanceof SwapReadInterruptedException;
   }

   protected abstract boolean cancelJoin();

   /**
    * Check if there are more rows. The rows are added by the join's worker threads, which
    * may wait for a lock this thread holds, so the wait is bounded by the lock-stall
    * watchdog. A worker that failed with a stall fails the reader too, the rows added so far
    * are not the whole join (bug #76967).
    */
   @Override
   public boolean moreRows(int row) {
      if(delegate.moreRows(row, "JoinTable.moreRows", getStallProgress(), getStallBlockers())) {
         return true;
      }

      throwStallFailure();
      addUserMessage();
      return false;
   }

   /**
    * The join's progress for the lock-stall watchdog (bug #76967). Created once, not on each
    * row read; a race creates an equivalent supplier.
    */
   private LongSupplier getStallProgress() {
      LongSupplier progress = stallProgress;

      if(progress == null) {
         stallProgress = progress = () -> addedRows + scannedRows;
      }

      return progress;
   }

   /**
    * The join's workers, the blockers of a reader for the lock-stall watchdog (bug #76967).
    * Created once, not on each row read.
    */
   private Supplier<Thread[]> getStallBlockers() {
      Supplier<Thread[]> blockers = stallBlockers;

      if(blockers == null) {
         stallBlockers = blockers = this::getWorkerThreads;
      }

      return blockers;
   }

   /**
    * Get the number of rows. The rows so far of a stalled worker are not the whole join
    * (bug #76967).
    */
   @Override
   public int getRowCount() {
      int count = super.getRowCount();

      if(count >= 0) {
         throwStallFailure();
         addUserMessage();
      }

      return count;
   }

   /**
    * Get the value of a cell. A read past the rows so far of a stalled worker fails, the
    * rows are not the whole join (bug #76967).
    */
   @Override
   public Object getObject(int r, int c) {
      if(stallFailure != null || baseFailure != null) {
         throwStallFailurePastEnd(r);
      }

      return super.getObject(r, c);
   }

   /**
    * Rethrow the worker's stall if {@code row} is past the rows added so far (bug #76967).
    */
   private void throwStallFailurePastEnd(int row) {
      int count = delegate.getRowCount();

      if(row >= (count < 0 ? -count - 1 : count)) {
         throwStallFailure();
      }
   }

   /**
    * Rethrow the stall (bug #76967), the lost swap file (bug #77651) or the load failure of a
    * base (bug #77966) a worker thread failed with, if any.
    */
   private void throwStallFailure() {
      LockStallException failure = stallFailure;

      if(failure != null) {
         throw new LockStallException(failure);
      }

      // nor are the rows so far of a worker that lost a swap file of a base (bug #77651), or
      // of a base that failed to load, for a reader that has to fail (bug #77966)
      RuntimeException baseFailure = this.baseFailure;

      if(baseFailure != null) {
         // a new instance for each reader: one thrown through a script cannot be serialized
         // once it is thrown again (bug #78084)
         throw DataUnavailable.copy(baseFailure);
      }
   }

   /**
    * Add the user messages of the worker threads, e.g. the warning of a base that failed to
    * load, on the reader's thread at the end of the join (bug #77966).
    */
   private void addUserMessage() {
      UserMessage msg = userMsg;

      if(msg != null) {
         Tool.addUserMessage(msg);
      }
   }

   /**
    * Get the worker threads adding the joined rows, for the lock-stall watchdog.
    */
   protected abstract Thread[] getWorkerThreads();

   /**
    * Record the stall a worker thread failed with (bug #76967). A copy is kept, which is never
    * thrown: the failure may be thrown on through a script, which adds a suppressed stack
    * trace element that cannot be serialized to it (bug #78084).
    */
   void setStallFailure(LockStallException failure) {
      stallFailure = failure.copy();
   }

   /**
    * Record the lost swap file a worker thread failed with, before it completes the join
    * (bug #77651).
    */
   void setSwapFailure(SwapFileReadException failure) {
      // a copy, as for a stall (bug #78084)
      baseFailure = failure.copy();
   }

   /**
    * Record the load failure of a base a worker thread failed with, before it completes the
    * join (bug #77966).
    */
   void setLoadFailure(TableLoadException failure) {
      // a copy, as for a stall (bug #78084)
      baseFailure = DataUnavailable.copy(failure);
   }

   /**
    * Keep the user messages of a worker thread for the readers, before it completes the join:
    * they are lost with the worker thread otherwise (bug #77966).
    */
   synchronized void addWorkerMessage(UserMessage msg) {
      UserMessage userMsg = this.userMsg;
      this.userMsg = userMsg == null ? msg : userMsg.merge(msg);
   }

   /**
    * Keep the user messages of the calling worker thread, e.g. the warning of a base that failed
    * to load, for the readers. Called by a worker before it completes the join (bugs #77966,
    * #78071).
    */
   void keepWorkerMessages() {
      try {
         UserMessage msg = Tool.getUserMessage();

         if(msg != null) {
            addWorkerMessage(msg);
         }
      }
      catch(RuntimeException ex) {
         LOG.warn("Failed to collect the join user messages", ex);
         Tool.clearUserMessage();
      }
   }

   /**
    * Count a base row read by a worker thread, progress for the lock-stall watchdog even if
    * the row joins nothing (bug #76967). Two workers may race on the increment; a lost
    * update still changes the value, which is all the watchdog checks.
    */
   void addScannedRow() {
      scannedRows++;
   }

   /**
    * Adds a row to this table that is a join between the specified rows of
    * the left- and right-hand tables. If -1 is passed for either parameter,
    * the columns for that table will be filled with null. This is used for
    * outer joins.
    *
    * @param leftRow  the index of the row in the left-hand table.
    * @param rightRow the index of the row in the right-hand table.
    */
   public synchronized void addRow(int leftRow, int rightRow) {
      pendingRows.add(new int[]{ leftRow, rightRow });
      // progress for the lock-stall watchdog, the rows are buffered before they are added
      addedRows++;

      if(pendingRows.size() == 0x1fff * 20) {
         flushPending();
      }
   }

   protected synchronized void flushPending() {
      // sort the row index so the base table rows are in order. this may reduce
      // the swapping when rows are random
      pendingRows.sort(
         Comparator.comparingInt((int[] v) -> v[0])
            .thenComparingInt(v -> v[1]));

      for(int[] row : pendingRows) {
         super.addRow(new Object[]{ row[0], row[1] });
      }

      pendingRows.clear();
   }

   /**
    * Get the base table to delegate calls.
    */
   public TableRef getTableRef(int row, int col) {
      if(stallFailure != null || baseFailure != null) {
         throwStallFailurePastEnd(row);
      }

      int lcols = leftTable.getColCount();

      if(col < lcols) {
         int row0 = getInt(row, 0);

         if(row0 < 0) {
            return new TableRef(dummy, row0, col);
         }

         return new TableRef(leftTable, row0, col);
      }
      else {
         int row0 = getInt(row, 1);

         if(row0 < 0) {
            return new TableRef(dummy, row0, col);
         }

         return new TableRef(rightTable, row0, rightColMap[col - lcols]);
      }
   }

   // Get the num of columns in joined table
   public int getJoinColCount() {
      if(joinColCnt != null) {
         return joinColCnt;
      }

      if(leftTable == null || rightTable == null) {
         return 0;
      }

      int lcols = leftTable.getColCount();
      int rcols = rightTable.getColCount();
      return joinColCnt = lcols + rcols - (includeRightJoinCols ? 0 : rightCols.length);
   }

   @Override
   public Class<?> getColType(int col) {
      int leftColCnt = leftTable.getColCount();

      if(col < leftColCnt) {
         return leftTable.getColType(col);
      }

      return rightTable.getColType(rightColMap[col - leftColCnt]);
   }

   TableDataDescriptor createDescriptor(JoinTableLens parent) {
      return new DefaultTableDataDescriptor(parent) {
         /**
          * Get meta info of a specified table data path.
          *
          * @param path the specified table data path.
          * @return meta info of the table data path.
          */
         @Override
         public XMetaInfo getXMetaInfo(TableDataPath path) {
            if(!path.isCell()) {
               return null;
            }

            Object obj = mmap.get(path);

            if(obj instanceof XMetaInfo) {
               return (XMetaInfo) obj;
            }
            else if(obj != null) {
               return null;
            }

            if(leftTable == null || rightTable == null) {
               return null;
            }

            TableDataDescriptor descriptor;
            BinaryTableDataPath binaryPath = path instanceof BinaryTableDataPath ?
               (BinaryTableDataPath) path : null;
            TableDataPath opath;
            String header = path.getPath()[0];
            int cidx = path.getColIndex();
            int lcount = leftTable.getColCount();

            if(cidx >= 0 && cidx < lcount) {
               descriptor = leftTable.getDescriptor();
            }
            else if(cidx >= 0) {
               descriptor = rightTable.getDescriptor();
            }
            else if(containsColumn(leftTable, header) &&
               (binaryPath == null || !binaryPath.isRightTable()))
            {
               descriptor = leftTable.getDescriptor();
            }
            else if(containsColumn(rightTable, header)) {
               descriptor = rightTable.getDescriptor();
            }
            else {
               mmap.put(path, Tool.NULL);
               return null;
            }

            opath = new TableDataPath(path.getLevel(), path.getType(),
                                      path.getDataType(), new String[] {header});
            XMetaInfo minfo = descriptor.getXMetaInfo(opath);
            mmap.put(path, minfo == null ? Tool.NULL : (Object) minfo);

            return minfo;
         }

         @Override
         public List<TableDataPath> getXMetaInfoPaths() {
            List<TableDataPath> list = new ArrayList<>();

            if(!mmap.isEmpty()) {
               list.addAll(mmap.keySet());
            }

            return list;
         }

         /**
          * Check if contains format.
          *
          * @return true if contains format.
          */
         @Override
         public boolean containsFormat() {
            return (leftTable != null && leftTable.containsFormat()) ||
               (rightTable != null && rightTable.containsFormat());
         }

         /**
          * Check if contains drill.
          *
          * @return <tt>true</tt> if contains drill.
          */
         @Override
         public boolean containsDrill() {
            return (leftTable != null && leftTable.containsDrill()) ||
               (rightTable != null && rightTable.containsDrill());
         }

         @Override
         public TableDataPath getCellDataPath(int row, int col) {
            BinaryTableDataPath path =
               new BinaryTableDataPath(super.getCellDataPath(row, col));
            path.setRightTable(col >= leftTable.getColCount());

            return path;
         }
      };
   }

   /**
    * Check if contains a column.
    */
   private boolean containsColumn(XTable table, String header) {
      if(table == null) {
         return false;
      }

      for(int i = 0; i < table.getColCount(); i++) {
         String col = Util.getHeader(table, i).toString();

         if(col.equals(header)) {
            return true;
         }
      }

      return false;
   }

   public int getMaxRows() {
      return maxRows;
   }

   public boolean isMaxAlert() {
      return maxAlert;
   }

   public void setMaxAlert(boolean maxAlert) {
      this.maxAlert = maxAlert;
   }

   void clearMetadata() {
      mmap.clear();
   }

   public int getJoinType() {
      return joinType;
   }

   public TableLens getLeftTable() {
      return leftTable;
   }

   public TableLens getRightTable() {
      return rightTable;
   }

   protected boolean isCaseSensitive() {
      return csensitive;
   }

   /**
    * Add a joined data row unless the max rows limit is already reached, and check the limit.
    * The check and the add are atomic, so concurrent scanner threads cannot go over the limit.
    * @return true if the limit is reached and no more rows should be added.
    */
   protected synchronized boolean addRowWithinLimit(int leftRow, int rightRow) {
      if(dataRowCnt >= maxRows) {
         maxAlert = true;
         return true;
      }

      addRow(leftRow, rightRow);
      return checkMaxRows();
   }

   protected boolean checkMaxRows() {
      if(++dataRowCnt >= maxRows) {
         maxAlert = true;
         return true;
      }

      return false;
   }

   /**
    * Normalize a numeric key to a double so different number types match. A whole number
    * above 2^53 that a double can not hold keeps its exact value, otherwise neighbouring
    * values would join each other (bug #82378).
    */
   static Object normalizeNumber(Number num) {
      if(num instanceof Long || num instanceof java.math.BigInteger ||
         num instanceof java.math.BigDecimal)
      {
         java.math.BigDecimal bd = num instanceof java.math.BigDecimal ?
            (java.math.BigDecimal) num : num instanceof Long ?
            java.math.BigDecimal.valueOf(num.longValue()) :
            new java.math.BigDecimal((java.math.BigInteger) num);
         double d = bd.doubleValue();

         if(Math.abs(d) > 9007199254740992.0 && !Double.isInfinite(d) &&
            bd.stripTrailingZeros().scale() <= 0 &&
            new java.math.BigDecimal(d).compareTo(bd) != 0)
         {
            return bd.stripTrailingZeros();
         }

         return d;
      }

      return num.doubleValue();
   }

   protected Object normalizeKeyValue(Object value) {
      if(value == null) {
         return null;
      }
      else if(value instanceof String) {
         value = ((String) value).trim();

         if(!csensitive) {
            value = ((String) value).toLowerCase();
         }
      }
      else if(value instanceof Number) {
         value = normalizeNumber((Number) value);
      }
      else if(value instanceof Date) {
         value = ((Date) value).getTime() / 1000;
      }
      else if(!(value instanceof Object[])) {
         value = value.toString().trim();
      }

      return value;
   }

   private final TableLens dummy = new AbstractTableLens() {
      public int getRowCount() {
         return JoinTable.this.getRowCount();
      }

      public int getColCount() {
         return JoinTable.this.getColCount();
      }

      public Object getObject(int r, int c) {
         return null;
      }
   };

   /**
    * A reference to a table to delegate method calls.
    */
   static class TableRef {
      public TableRef(TableLens table, int row, int col) {
         this.table = table;
         this.row = row;
         this.col = col;
      }

      public TableLens table;
      public int row;
      public int col;
   }

   private TableLens leftTable;
   private TableLens rightTable;
   private int joinType;
   private boolean includeRightJoinCols;
   private int[] rightCols;
   // volatile: set before cancelJoin() wakes the readers on other threads (bug #78200)
   private volatile boolean cancelled = false;
   private int headerRowCount = 0;
   // map from right table col index (in join table) to base right table col
   private int[] rightColMap;
   private boolean invalid;
   private final List<int[]> pendingRows = new ObjectArrayList<>();
   private final HashMap<TableDataPath, Object> mmap = new HashMap<>();
   private transient int dataRowCnt = 0;
   private transient int maxRows = Integer.MAX_VALUE;
   private transient boolean maxAlert = false;
   private transient boolean csensitive;
   // joined rows buffered so far, and the stall a worker failed with (bug #76967)
   private transient volatile long addedRows;
   // base rows read by the workers, joined or not (bug #76967)
   private transient volatile long scannedRows;
   private transient volatile LockStallException stallFailure;
   // the lost swap file (bug #77651) or the base load failure (bug #77966) a worker failed with
   private transient volatile RuntimeException baseFailure;
   // the user messages of the worker threads, for the readers (bug #77966)
   private transient volatile UserMessage userMsg;
   // the watchdog suppliers of moreRows, see getStallProgress()
   private transient LongSupplier stallProgress;
   private transient Supplier<Thread[]> stallBlockers;
   private transient Integer joinColCnt;
   private static final Logger LOG = LoggerFactory.getLogger(JoinTable.class);
}
