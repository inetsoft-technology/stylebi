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
package inetsoft.report.composition.execution;

import inetsoft.report.TableLens;
import inetsoft.report.composition.WorksheetService;
import inetsoft.report.internal.table.TableFormat;
import inetsoft.uql.ConditionList;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.ConditionUtil;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.TextVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.uql.viewsheet.internal.kpicard.*;
import inetsoft.uql.viewsheet.internal.richtitle.ProgressRun;
import inetsoft.uql.viewsheet.internal.richtitle.ShortTexts;
import inetsoft.util.*;
import inetsoft.util.script.ScriptException;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.text.Format;
import java.text.NumberFormat;
import java.time.*;
import java.util.*;
import java.util.function.Supplier;

/**
 * All the data of a KPI card: its value, the earlier value, the target and the trend, or the row
 * it shows. It reads at most {@link #MAX_READS} tables, one after the other. A part that can't be
 * worked out is missing; a read that was stopped, cancelled or lost its data fails the query.
 */
class KpiCardVSAQuery extends VSAQuery {
   /**
    * Evaluate the target and the date of the card and collect the conditions of its reads. It
    * runs scripts, so the caller holds the write lock of the sandbox.
    */
   KpiCardVSAQuery(ViewsheetSandbox box, TextVSAssembly text) throws Exception {
      this(box, text, false, null);
   }

   /**
    * @param draft true for a card that isn't in the viewsheet: its binding is resolved here, and
    *              nothing of the open dashboard changes or is told about it.
    * @param unbound why the binding could not be resolved, null if it was.
    */
   KpiCardVSAQuery(ViewsheetSandbox box, TextVSAssembly text, boolean draft, Exception unbound)
      throws Exception
   {
      super(box, text.getName());
      this.info = (TextVSAssemblyInfo) text.getVSAssemblyInfo();
      this.draft = draft;
      this.queryName = draft ? vname + DRAFT : vname;
      this.request = WorksheetService.ASSET_EXCEPTIONS.get();
      KpiCard settings = info.getKpiCard();

      // turned into a plain text meanwhile
      if(settings == null) {
         card = null;
         output = text;
         return;
      }

      card = settings.clone();

      if(unbound != null) {
         fail(unbound);
      }

      if(card.isTargetTyped()) {
         target = ProgressRun.number(evaluate(text, settings.getTarget()));
      }

      if(isDateUsed()) {
         date = toDate(evaluate(text, settings.getDate()));
      }

      // the reads leave the format and the drill of the value here
      output = (TextVSAssembly) text.clone();
      ScalarBindingInfo binding = output.getScalarBindingInfo();
      table = binding == null || binding.isEmpty() ? null : binding.getTableName();
      foreign = draft && !(getViewsheet().getAssembly(vname) instanceof OutputVSAssembly stored &&
         Objects.equals(stored.getTableName(), table));

      if(table != null) {
         filters = createFilters(table, isRow() ? null : card.getDateField());
      }

      if(card.isTrendTableUsed()) {
         trendFilters = createFilters(card.getTrendTable(), card.getTrendDateField());
      }
   }

   private Object evaluate(TextVSAssembly text, DynamicValue value) throws Exception {
      try {
         box.executeCardValue(value, text, draft);
         return value.getRValue() instanceof Object[] values ?
            values.length == 0 ? null : values[0] : value.getRValue();
      }
      catch(Exception ex) {
         value.setRValue(null);
         fail(ex);
         return null;
      }
   }

   private KpiCardFilters createFilters(String table, String date) throws Exception {
      try {
         return new KpiCardFilters(box, table, date);
      }
      catch(Exception ex) {
         fail(ex);
         return null;
      }
   }

   /**
    * Get the {@link KpiCardData}.
    */
   @Override
   public Object getData() throws Exception {
      if(card == null) {
         return KpiCardData.EMPTY;
      }

      // the user sees the failure of the value only, and a failed read must not switch the
      // dashboard to metadata
      List<Exception> exceptions = WorksheetService.ASSET_EXCEPTIONS.get();
      WorksheetService.ASSET_EXCEPTIONS.remove();

      try {
         if(table != null && filters == null) {
            valueFailed = true;
         }
         else {
            checkColumn();

            if(isRow()) {
               readRow();
            }
            else {
               calculate();
            }
         }
      }
      finally {
         if(exceptions != null) {
            WorksheetService.ASSET_EXCEPTIONS.set(exceptions);
         }
      }

      if(valueFailed) {
         if(exceptions != null && failure != null && !draft) {
            exceptions.add(failure);
         }

         return KpiCardData.builder().limited(limited).error(error).build();
      }

      addNumbers();
      return data.moreRows(moreRows).limited(limited).error(error).build();
   }

   /**
    * Tell why there is no value if its column is gone or hidden from the user.
    */
   private void checkColumn() throws Exception {
      ScalarBindingInfo binding = output.getScalarBindingInfo();

      if(table == null || !filters.isRead() || binding.getColumn() != null && !isValueConcealed()) {
         return;
      }

      String column = binding.getColumnValue();
      column = VSUtil.isDynamicValue(column) ? binding.getRuntimeColumnValue() : column;

      // none chosen yet
      if(column != null && !column.isEmpty() && !"null".equals(column)) {
         fail(new ColumnNotFoundException(
            Catalog.getCatalog().getString("kpiCard.column.unusable", column)));
      }
   }

   private boolean isValueConcealed() {
      return !isSample() &&
         output.getScalarBindingInfo().getColumn() instanceof ColumnRef column &&
         filters.isConcealed(column);
   }

   private boolean isRow() {
      return card.getMode() == KpiCard.Mode.ROW;
   }

   /**
    * Check if a date field can be read. The filters on one that the worksheet hides still count.
    */
   private static boolean isDateOffered(KpiCardFilters filters, String date) {
      return filters.getDateColumn() != null && filters.getColumn(date) != null;
   }

   private boolean isDateUsed() {
      return !isRow() && card.getComparison() != KpiCard.Comparison.NONE &&
         card.getThisPeriod() == KpiCard.ThisPeriod.DATE && card.getDate() != null;
   }

   // ------------------------------------------------------------------ calculated values

   private void calculate() throws Exception {
      if(table == null) {
         info.setXDrillInfo(null);
         return;
      }

      ScalarBindingInfo binding = output.getScalarBindingInfo();
      boolean dated = card.getDateField() != null && filters.isRead() && isAggregated(binding);
      boolean comparing = dated && card.getComparison() != KpiCard.Comparison.NONE;
      boolean trend = dated && card.getTrend() != KpiCard.Trend.NONE;

      if(isSample()) {
         readValue(getStrict());
         addSamples(comparing, trend);
         return;
      }

      // nor has any period
      if(filters.isRead() && isValueConcealed()) {
         return;
      }

      if((comparing || trend) && !isDateOffered(filters, card.getDateField())) {
         fail(new ColumnNotFoundException(Catalog.getCatalog().getString(
            "kpiCard.column.unusable", card.getDateField())));

         // the period of the value isn't known, the sum of all rows would be wrong
         if(comparing) {
            return;
         }

         trend = false;
      }

      LocalDateTime last;

      if(!comparing) {
         readValue(getStrict());
         last = trend && !valueFailed ? getLastDate(filters, output, false) : null;
      }
      else if(card.getThisPeriod() == KpiCard.ThisPeriod.FOLLOW) {
         last = follow(trend);
      }
      else {
         last = readSetPeriod(trend);
      }

      if(trend && !valueFailed && last != null) {
         readTrend(filters, output, last, card.getTrendUnit() == null ?
            card.getComparisonUnit() : card.getTrendUnit(), false);
      }
   }

   /**
    * Read the value of the dates that the dashboard shows, and the one before.
    *
    * @return an instant in the last unit of the trend, null if it isn't known.
    */
   private LocalDateTime follow(boolean trend) throws Exception {
      KpiFilterDates dates = filters.getDates();
      boolean lastN = card.getComparison() == KpiCard.Comparison.LAST_N;
      boolean open = dates.kind() == KpiFilterDates.Kind.OPEN;

      if(dates.kind() == KpiFilterDates.Kind.NONE ||
         open && dates.start() == null && dates.end() == null)
      {
         Newest newest = readNewest(filters, output, "Max", filters.getStrict(), true, false);

         if(newest.date() == null) {
            // which period the value covers isn't known
            valueFailed = newest.failed();
            return null;
         }

         LocalDateTime anchor = newest.date();
         Newest all = newest;

         // the newest date past the viewer's filters can't be older
         if(card.isLikeWithLike() && !lastN && isFiltered() && anchor.toLocalDate().isBefore(
            KpiPeriods.unitOf(anchor, card.getComparisonUnit(), weekStart).lastDay()))
         {
            all = readNewest(filters, output, "Max", filters.getHidden(), false, false);
         }

         readPeriods(getPeriods(null, anchor, all), filters.getStrict(), trend);
         return anchor;
      }

      readValue(filters.getStrict());

      if(valueFailed) {
         return null;
      }

      if(dates.kind() == KpiFilterDates.Kind.RANGE) {
         Newest all = card.isLikeWithLike() && !lastN ?
            readNewest(filters, output, "Max", filters.getHidden(), false, false) : Newest.NONE;
         readOther(getPeriods(dates.span(), null, all));
         return before(dates.end());
      }

      if(!open) {
         return getLastDate(filters, output, false);
      }

      // it ends with the newest date
      if(dates.end() == null) {
         LocalDateTime newest =
            readNewest(filters, output, "Max", filters.getStrict(), true, false).date();

         if(newest != null) {
            readOther(getPeriods(new DateSpan(dates.start(), dayAfter(newest)), null, Newest.NONE));
         }

         return newest;
      }

      readFromOldest(dates.end(), trend);
      return before(dates.end());
   }

   /**
    * Read the earlier value of dates without a start. They begin with the oldest date, so only
    * the same dates of the year before can have rows of their own.
    */
   private void readFromOldest(LocalDateTime end, boolean trend) throws Exception {
      boolean lastYear = card.getComparison() == KpiCard.Comparison.LAST_YEAR;
      boolean cut = lastYear && card.isLikeWithLike();
      LocalDateTime start = null;

      // value, oldest date, newest date, earlier period, trend: one too many
      if(!cut || !trend) {
         LocalDateTime oldest =
            readNewest(filters, output, "Min", filters.getStrict(), true, false).date();
         start = oldest == null ? null : oldest.toLocalDate().atStartOfDay();
      }

      if(start == null && !lastYear) {
         return;
      }

      DateSpan span = new DateSpan(start == null ? end.minusYears(LONG_AGO) : start, end);

      if(lastYear) {
         readOther(getPeriods(span, null, cut ?
            readNewest(filters, output, "Max", filters.getHidden(), false, false) : Newest.NONE));
      }

      period = start == null ? null : span;
   }

   /**
    * Read the periods of today or of the date set, which no date filter of the viewer changes.
    */
   private LocalDateTime readSetPeriod(boolean trend) throws Exception {
      boolean today = card.getThisPeriod() == KpiCard.ThisPeriod.TODAY;
      LocalDateTime anchor = today ? clock.get() : date;

      if(anchor == null) {
         if(error == null) {
            fail(new IllegalArgumentException(
               Catalog.getCatalog().getString("kpiCard.date.missing")));
         }

         return null;
      }

      Newest newest = today ? new Newest(anchor, true, false) :
         !card.isLikeWithLike() || card.getComparison() == KpiCard.Comparison.LAST_N ? Newest.NONE :
         readNewest(filters, output, "Max", filters.getHidden(), false, false);
      KpiPeriods.Result periods = getPeriods(null, anchor, newest);
      readPeriods(periods, filters.getWide(), trend);
      return before(periods.whole().end());
   }

   private KpiPeriods.Result getPeriods(DateSpan filter, LocalDateTime anchor, Newest newest) {
      KpiPeriods.Result periods = KpiPeriods.of(
         new KpiPeriods.Settings(card.getComparison(), card.getComparisonUnit(), card.getCount(),
                                 card.getThisPeriod(), card.isLikeWithLike(), weekStart),
         filter, anchor, newest.date());
      period = periods.whole();
      label = periods.label();

      // where to cut the earlier period isn't known
      return newest.known() ? periods :
         new KpiPeriods.Result(periods.current(), periods.whole(), null, periods.label(), false);
   }

   /**
    * Read the value of a period and the one before.
    */
   private void readPeriods(KpiPeriods.Result periods, ConditionList selections, boolean trend)
      throws Exception
   {
      ColumnRef column = filters.getDateColumn();
      DateSpan current = periods.current();
      DateSpan other = periods.other();
      // by the whole period, so that today's date doesn't change the kind of the query
      KpiCard.Period unit =
         other == null ? null : KpiPeriods.separatingUnit(periods.whole(), other, weekStart);
      boolean one = unit != null || reads + (trend ? 3 : 2) > MAX_READS;

      if(other == null || !one) {
         KpiTableQuery query = createQuery(output, selections).during(column, current).warnOfLimit();
         setValue(run(query), KpiTableQuery::getValue);

         if(other != null && !valueFailed) {
            readOther(periods, selections);
         }

         return;
      }

      KpiTableQuery query =
         createQuery(output, selections).during(column, current, other).warnOfLimit();
      query = run(unit == null ? query.groupByPeriods() : query.groupBy(column, unit));
      setValue(query, read -> read.getValue(current));

      if(query != null && !query.isCut()) {
         setPrevious(query.getValue(other));
      }
   }

   private void readOther(KpiPeriods.Result periods) throws Exception {
      readOther(periods, filters.getWide());
   }

   private void readOther(KpiPeriods.Result periods, ConditionList selections) throws Exception {
      if(periods.other() != null) {
         KpiTableQuery query =
            run(createQuery(output, selections).during(filters.getDateColumn(), periods.other()));

         if(query != null && !query.isCut()) {
            setPrevious(query.getValue());
         }
      }
   }

   private ConditionList getStrict() {
      return filters.isRead() ? filters.getStrict() : null;
   }

   private void readValue(ConditionList selections) throws Exception {
      setValue(run(createQuery(output, selections).warnOfLimit()), KpiTableQuery::getValue);
   }

   private void setValue(KpiTableQuery query, ValueReader reader) {
      if(query == null) {
         valueFailed = true;
         return;
      }

      value = reader.read(query);

      if(value instanceof Number number && !Double.isFinite(number.doubleValue())) {
         value = null;
      }

      TextVSAssemblyInfo read = (TextVSAssemblyInfo) query.getOutput().getVSAssemblyInfo();
      info.setDefaultFormat(read.getDefaultFormat());
      info.setXDrillInfo(read.getXDrillInfo());
      getOutputInfo().setDefaultFormat(read.getDefaultFormat());
   }

   private void setPrevious(Object value) {
      AggregateFormula formula = output.getScalarBindingInfo().getAggregateFormula();
      previous = KpiCardMath.previous(
         value, AggregateFormula.COUNT_ALL.equals(formula) ||
            AggregateFormula.COUNT_DISTINCT.equals(formula));
   }

   private static boolean isAggregated(ScalarBindingInfo binding) {
      AggregateFormula formula = binding.getAggregateFormula();
      return binding.getColumn() instanceof ColumnRef column && (VSUtil.isAggregateCalc(column) ||
         formula != null && !AggregateFormula.NONE.equals(formula));
   }

   // ------------------------------------------------------------------ row

   private void readRow() throws Exception {
      if(table != null) {
         TextVSAssembly row = (TextVSAssembly) output.clone();
         ScalarBindingInfo binding = withoutAggregate(output.getScalarBindingInfo());
         row.setScalarBindingInfo(binding);
         KpiTableQuery query = run(createQuery(
            row, getStrict()).limitRows(2));
         setValue(query, KpiTableQuery::getFirstValue);

         if(valueFailed) {
            return;
         }

         // two rows are read on purpose
         limited = false;
         readFields(query.getTable(), binding.getScale());
      }
      else {
         info.setXDrillInfo(null);
      }

      if(trendFilters != null && isSample()) {
         addSampleTrend();
      }
      else if(trendFilters != null) {
         readRowTrend();
      }
   }

   // not a clone, which shares its values with the binding of the card
   private static ScalarBindingInfo withoutAggregate(ScalarBindingInfo binding) {
      DataRef column = binding.getColumn();
      ScalarBindingInfo copy = new ScalarBindingInfo();
      copy.setType(binding.getType());
      copy.setTableName(binding.getTableName());
      copy.setColumnValue(column == null ? binding.getColumnValue() : column.getName());
      copy.setColumn(column);
      copy.setColumnType(binding.getColumnType());
      copy.setAggregateValue(AggregateFormula.NONE.getFormulaName());
      copy.setScale(binding.getScale());
      return copy;
   }

   private void readFields(TableLens lens, int scale) throws Exception {
      int row = lens == null ? 0 : lens.getHeaderRowCount();

      if(lens == null || !lens.moreRows(row)) {
         return;
      }

      Map<String, Object> fields = new LinkedHashMap<>();

      for(int i = 0; i < lens.getColCount(); i++) {
         fields.putIfAbsent(Tool.toString(lens.getObject(0, i)), lens.getObject(row, i));
      }

      data.fields(fields);
      moreRows = lens.moreRows(row + 1);
      previous = scale(KpiCardMath.number(getMapped(fields, card.getPreviousColumn())), scale);

      if(card.getTargetColumn() != null) {
         target = scale(KpiCardMath.number(getMapped(fields, card.getTargetColumn())), scale);
      }
   }

   // a mapped column is shown in the unit of the value
   private static Number scale(Number number, int scale) {
      return number == null || scale <= 1 ? number : (Number) (number.doubleValue() / scale);
   }

   private Object getMapped(Map<String, Object> fields, String column) throws Exception {
      if(column != null && !fields.containsKey(column)) {
         fail(new ColumnNotFoundException(
            Catalog.getCatalog().getString("kpiCard.column.unusable", column)));
      }

      return column == null ? null : fields.get(column);
   }

   private void readRowTrend() throws Exception {
      String name = card.getTrendTable();

      if(!trendFilters.isRead() || card.getTrendDateField() == null ||
         card.getTrendMeasure() == null)
      {
         return;
      }

      ColumnRef measure = trendFilters.getColumn(card.getTrendMeasure());

      if(measure == null || !isDateOffered(trendFilters, card.getTrendDateField())) {
         fail(new ColumnNotFoundException(Catalog.getCatalog().getString(
            "kpiCard.column.unusable",
            measure == null ? card.getTrendMeasure() : card.getTrendDateField())));
         return;
      }

      TextVSAssembly trend = (TextVSAssembly) KpiTableQuery.bind(
         output, name, measure, card.getTrendAggregate());
      // the card's conditions choose its row
      trend.setPreConditionList(null);
      // brushing belongs to the card's table
      boolean own = !name.equals(table);
      LocalDateTime last = getLastDate(trendFilters, trend, own);

      if(last != null) {
         readTrend(trendFilters, trend, last, card.getTrendUnit() == null ?
            KpiCard.Period.MONTH : card.getTrendUnit(), own);
      }
   }

   // ------------------------------------------------------------------ dates and trend

   /**
    * Get an instant in the last unit of a trend: the end of the filtered dates, else the newest
    * date.
    */
   private LocalDateTime getLastDate(KpiCardFilters filters, TextVSAssembly output, boolean own)
      throws Exception
   {
      KpiFilterDates dates = filters.getDates();

      return dates.kind() == KpiFilterDates.Kind.EMPTY ? null :
         dates.end() != null ? before(dates.end()) :
         readNewest(filters, output, "Max", filters.getStrict(), true, own).date();
   }

   /**
    * @param viewer false to leave out the viewer's filters.
    * @param own    true for a trend's own table, which brushing doesn't filter.
    */
   private Newest readNewest(KpiCardFilters filters, TextVSAssembly output, String formula,
                             ConditionList selections, boolean viewer, boolean own)
      throws Exception
   {
      TextVSAssembly bound = (TextVSAssembly) KpiTableQuery.bind(
         output, output.getTableName(), filters.getDateColumn(), formula);
      KpiTableQuery query = createQuery(bound, selections);

      if(!viewer || own) {
         query.withoutViewerFilters();
      }

      query = run(query);

      // rows that a limit left out can hold a newer date
      return query == null || query.isCut() ? new Newest(null, false, query == null) :
         new Newest(query.getValue() instanceof Date value ? KpiFilterDates.toLocal(value) : null,
                    true, false);
   }

   private void readTrend(KpiCardFilters filters, TextVSAssembly output, LocalDateTime last,
                          KpiCard.Period unit, boolean own) throws Exception
   {
      List<LocalDateTime> starts =
         KpiPeriods.trendUnits(last, unit, card.getTrendPoints(), weekStart);
      DateSpan span =
         new DateSpan(starts.get(0), KpiPeriods.unitOf(last, unit, weekStart).end());
      KpiTableQuery query = createQuery(output, filters.getWide())
         .during(filters.getDateColumn(), span).groupBy(filters.getDateColumn(), unit);

      if(own) {
         query.withoutViewerFilters();
      }

      query = run(query);

      if(query != null && !query.isCut()) {
         List<Double> points = new ArrayList<>();

         for(Object point : query.getValues(starts)) {
            Number number = KpiCardMath.number(point);
            points.add(number == null ? null : (Double) number.doubleValue());
         }

         if(points.stream().anyMatch(Objects::nonNull)) {
            data.trend(points);
         }
      }
   }

   /**
    * Check if the viewer filters the table, so that the newest date shown need not be the newest.
    */
   private boolean isFiltered() {
      return filters.isFilteredByViewer() || !foreign && (box.getBrushingChart(vname) != null ||
         output.getTipConditionList() != null && !output.getTipConditionList().isEmpty() ||
         !ConditionUtil.isEmpty(ConditionUtil.getMergedDrillFilterCondition(
            getViewsheet(), ConditionUtil.getAssemblySource(output))));
   }

   private static LocalDateTime before(LocalDateTime end) {
      return end.minusNanos(1);
   }

   private static LocalDateTime dayAfter(LocalDateTime time) {
      return time.toLocalDate().plusDays(1).atStartOfDay();
   }

   // ------------------------------------------------------------------ reads

   private KpiTableQuery createQuery(TextVSAssembly output, ConditionList selections) {
      KpiTableQuery query = new KpiTableQuery(box, output, selections);

      // a cube
      if(filters != null && !filters.isRead() && Objects.equals(output.getTableName(), table)) {
         query.ofSharedTable();
      }

      // the brush is on the table of the text in the viewsheet
      if(foreign) {
         query.withoutViewerFilters();
      }

      return query;
   }

   /**
    * Run a read.
    *
    * @return the read, null if it failed.
    */
   private KpiTableQuery run(KpiTableQuery query) throws Exception {
      // cancelled between two reads
      if(lastRead != null && lastRead.isFetchCancelled()) {
         throw new CancelledException("Query cancelled: " + vname);
      }

      if(reads++ == 0) {
         query.cancelRunning();
      }

      boolean forced = query.isBaseTable();
      query.onBaseTable(baseTable);
      query.trackAs(queryName);
      query.setMetadata(isMetadata());
      lastRead = query;
      List<UserMessage> before = Tool.peekUserMessages();

      try {
         query.read();
      }
      catch(Exception ex) {
         boolean first = failure == null;
         fail(ex);

         if(first) {
            error = withoutClassName(
               withoutTableName(error, query.getOutput().getTableName(), before));
         }

         return null;
      }

      baseTable = baseTable || !forced && query.isBaseTable();
      limited = limited || query.isCut();
      return query;
   }

   /**
    * Take a failure for missing data, unless it says nothing about the data.
    */
   private void fail(Exception ex) throws Exception {
      KpiTableQuery.rethrowTransient(ex);

      if(failure != null) {
         LOG.debug("Failed to read more data of the card {}", vname, ex);
         return;
      }

      failure = ex;
      error = withoutClassName(getMessage(ex));

      // a script's failure is logged where it ran
      if(draft || ex instanceof ScriptException || !box.isFirstCardFailure(vname, request)) {
         LOG.debug("Failed to read the data of the card {}", vname, ex);
      }
      else {
         LOG.warn("Failed to read the data of the card {}", vname, ex);
      }
   }

   /**
    * Get what a database or a script says, without the names of the queries around it.
    */
   private static String getMessage(Throwable ex) {
      String message = ex.toString();
      Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());

      for(Throwable t = ex; t != null && seen.add(t); t = t.getCause()) {
         if(t.getMessage() != null && !t.getMessage().isBlank()) {
            message = t.getMessage();
         }
      }

      return message;
   }

   /**
    * Leave out the names of the Java exceptions that a message begins with.
    */
   private static String withoutClassName(String message) {
      String text = message.replaceFirst("^(?:(?:\\w+\\.)+\\w*(?:Exception|Error):\\s*)+", "");
      return text.isBlank() ? message : text;
   }

   /**
    * Get the text of the database in place of a message that names the internal copy of a table.
    * The query leaves it in the messages of the user.
    * @param before the messages before the read.
    */
   private String withoutTableName(String message, String table, List<UserMessage> before) {
      if(table == null || !message.contains(box.getBoundTableName(table, vname))) {
         return message;
      }

      String failed = Catalog.getCatalog().getString("common.table.getDataFailed");
      List<UserMessage> told = Tool.peekUserMessages().stream()
         .filter(each -> each.getMessage() != null && each.getMessage().contains(failed + ": "))
         .toList();
      List<UserMessage> added = told.stream()
         .filter(each -> before.stream().noneMatch(old -> old == each)).toList();
      // a message that is pending already isn't added again
      told = added.isEmpty() ? told : added;

      // the messages of one read are joined
      String text = told.size() != 1 ? "" : StringUtils.substringBefore(
         StringUtils.substringAfter(told.get(0).getMessage(), failed + ": "), failed + ": ");
      return text.isBlank() ? failed : text.strip();
   }

   // ------------------------------------------------------------------ results

   private void addNumbers() {
      Catalog catalog = Catalog.getCatalog();
      Double change = KpiCardMath.difference(value, previous);
      Double targetChange = KpiCardMath.difference(value, target);
      Double targetPercent = KpiCardMath.ratio(value, target);
      data.value(value).target(target);

      if(sampled) {
         return;
      }

      ShortTexts texts = getTargetTexts(getOutputInfo(), target, targetChange, targetPercent);
      data.previous(previous).change(change)
         .percentChange(KpiCardMath.percentChange(value, previous))
         .targetChange(targetChange).targetPercent(targetPercent)
         .targetLabel(texts == null ? null : texts.text()).targetTexts(texts)
         .period(KpiCardTexts.period(catalog, period))
         .compareLabel(change == null ? null : KpiCardTexts.compareLabel(
            catalog, label, card.getComparisonUnit(), card.getCount()));
   }

   /**
    * Get a card's data with the text beside the target as its settings and its format are now.
    * Neither reads the data again.
    */
   static KpiCardData updateTargetLabel(TextVSAssemblyInfo info, KpiCardData data) {
      if(info.getKpiCard() == null) {
         return data;
      }

      ShortTexts texts = getTargetTexts(
         info, data.target(), data.targetChange(), data.targetPercent());
      String label = texts == null ? null : texts.text();
      return Objects.equals(label, data.targetLabel()) &&
         Objects.equals(texts, data.targetTexts()) ? data :
         data.toBuilder().targetLabel(label).targetTexts(texts).build();
   }

   private static ShortTexts getTargetTexts(TextVSAssemblyInfo info, Number target,
                                            Number change, Number percent)
   {
      Catalog catalog = Catalog.getCatalog();
      Locale locale = info.getRichTitleLocale();
      VSCompositeFormat shown = info.getRichTitleFormat();
      Format format = shown == null ? null :
         TableFormat.getFormat(shown.getFormat(), shown.getFormatExtent(), locale);
      // a text or a date around the value says nothing about the target
      format = format instanceof NumberFormat ? format : null;

      return info.getKpiCard().getTargetDisplay() == KpiCard.TargetDisplay.PROGRESS ?
         KpiCardTexts.targetPercentTexts(catalog, target, percent, format, locale) :
         change == null ? null : KpiCardTexts.targetDifferenceTexts(catalog, target, format);
   }

   private TextVSAssemblyInfo getOutputInfo() {
      return (TextVSAssemblyInfo) output.getVSAssemblyInfo();
   }

   /**
    * Check if the composer shows sample data, which no dates can be read from.
    */
   private boolean isSample() {
      return isMetadata() || !box.isRuntime() && getViewsheet().getViewsheetInfo().isMetadata();
   }

   /**
    * Show every piece that the settings ask for beside the sample value.
    */
   private void addSamples(boolean comparing, boolean trend) {
      Catalog catalog = Catalog.getCatalog();
      KpiCardData sample = KpiCardData.sample(card);
      sampled = true;

      if(comparing) {
         KpiPeriods.Label label = switch(card.getComparison()) {
            case LAST_N -> KpiPeriods.Label.COUNT;
            case LAST_YEAR -> KpiPeriods.Label.YEAR_UNIT;
            default -> KpiPeriods.Label.UNIT;
         };
         data.previous(sample.previous()).change(sample.change())
            .percentChange(sample.percentChange())
            .period(KpiCardTexts.period(catalog, KpiPeriods.unitOf(
               clock.get(), card.getComparisonUnit(), weekStart)))
            .compareLabel(KpiCardTexts.compareLabel(
               catalog, label, card.getComparisonUnit(), card.getCount()));
      }

      if(card.isTargetTyped()) {
         target = target == null ? sample.target() : target;
         ShortTexts texts = getTargetTexts(
            getOutputInfo(), target, sample.targetChange(), sample.targetPercent());
         data.targetChange(sample.targetChange()).targetPercent(sample.targetPercent())
            .targetLabel(texts == null ? null : texts.text()).targetTexts(texts);
      }

      if(trend) {
         addSampleTrend();
      }
   }

   private void addSampleTrend() {
      data.trend(KpiCardData.sample(card).trend());
   }

   /**
    * Get a date from what a date setting evaluates to, null if it is none.
    */
   static LocalDateTime toDate(Object value) {
      if(value instanceof java.sql.Time) {
         return null;
      }
      else if(value instanceof Date date) {
         return KpiFilterDates.toLocal(date);
      }
      else if(value instanceof LocalDateTime time) {
         return time;
      }
      else if(value instanceof LocalDate day) {
         return day.atStartOfDay();
      }
      else if(!(value instanceof String text) || text.isBlank()) {
         return null;
      }
      else {
         String trimmed = text.trim();

         try {
            return trimmed.length() <= 10 ? LocalDate.parse(trimmed).atStartOfDay() :
               LocalDateTime.parse(trimmed.replace(' ', 'T'));
         }
         catch(DateTimeException ex) {
            // the other formats of the product, which would read the 45th of a month
            return Character.isLetterOrDigit(trimmed.charAt(0)) ? null :
               toDate(Tool.getData(XSchema.TIME_INSTANT, trimmed) instanceof Date date ? date : null);
         }
      }
   }

   @FunctionalInterface
   private interface ValueReader {
      Object read(KpiTableQuery query);
   }

   /**
    * The newest or oldest date.
    *
    * @param date  null if there are no dates.
    * @param known false if it couldn't be read.
    */
   private record Newest(LocalDateTime date, boolean known, boolean failed) {
      static final Newest NONE = new Newest(null, true, false);
   }

   static final int MAX_READS = 4;
   // for tests
   static Supplier<LocalDateTime> clock = LocalDateTime::now;
   private static final int LONG_AGO = 1000;
   private static final String DRAFT = "^draft";
   private static final Logger LOG = LoggerFactory.getLogger(KpiCardVSAQuery.class);

   private final TextVSAssemblyInfo info;
   private final TextVSAssembly output;
   private final KpiCard card;
   private final boolean draft;
   private final String queryName;
   private final List<Exception> request;
   private final DayOfWeek weekStart = KpiFilterDates.getWeekStart();
   private final KpiCardData.Builder data = KpiCardData.builder();
   private String table;
   private boolean foreign;
   private KpiCardFilters filters;
   private KpiCardFilters trendFilters;
   private LocalDateTime date;
   private DateSpan period;
   private KpiPeriods.Label label;
   private Object value;
   private Number previous;
   private Number target;
   private int reads;
   private KpiTableQuery lastRead;
   private boolean baseTable;
   private boolean valueFailed;
   private boolean sampled;
   private boolean moreRows;
   private boolean limited;
   private Exception failure;
   private String error;
}
