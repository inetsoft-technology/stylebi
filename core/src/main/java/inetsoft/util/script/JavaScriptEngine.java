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
package inetsoft.util.script;

import inetsoft.report.internal.ImageLocation;
import inetsoft.report.internal.MetaImage;
import inetsoft.sree.SreeEnv;
import inetsoft.uql.viewsheet.internal.DateComparisonUtil;
import inetsoft.util.*;
import inetsoft.util.graphics.SVGSupport;
import inetsoft.util.script.graal.ScriptHostAccess;
import inetsoft.util.script.graal.ScriptScope;
import inetsoft.web.viewsheet.command.MessageCommand;
import inetsoft.util.pojava.datetime.DateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.*;
import java.io.*;
import java.net.URL;
import java.text.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.Lock;

/**
 * Static script utility functions and per-thread script state. These are the
 * Rhino-free remnants of the old Rhino-based JavaScriptEngine; the actual
 * scripting runtime is now provided by
 * {@link inetsoft.util.script.graal.GraalJavaScriptEngine}. Only the utility
 * functions used by scripts (date/number/array helpers) and the thread-local
 * script state (exec scope, error counts, on-click flag) remain here, since
 * they are referenced from many call sites across the code base.
 *
 * @version 6.1, 5/27/2004
 * @author InetSoft Technology Corp
 */
public class JavaScriptEngine {
   // increment script error count
   public static void incrementError(Object error) {
      getThreadLocals().scriptErrors.get().compute(error, (o, i) -> (i == null) ? 1 : ++i);
   }

   /**
    * Mark the current thread as executing a script by pushing the active
    * scope. Must be balanced with {@link #popExecScriptable()} in a finally
    * block. This is a dedicated per-thread stack scoped tightly to actual
    * script evaluation (mirrors the pre-GraalJS engine), and is intentionally
    * separate from {@link FormulaContext}'s scope stack (which is also pushed
    * during non-script operations such as viewsheet data processing).
    */
   public static void pushExecScriptable(ScriptScope scope) {
      getThreadLocals().execScriptable.get().push(scope);
   }

   /**
    * Pop the active script scope. Removes the thread-local entirely once the
    * stack is empty so reused (pooled) threads are not left flagged as script
    * threads.
    */
   public static void popExecScriptable() {
      Stack<ScriptScope> stack = getThreadLocals().execScriptable.get();

      if(!stack.isEmpty()) {
         stack.pop();
      }

      if(stack.isEmpty()) {
         getThreadLocals().execScriptable.remove();
      }
   }

   /**
    * Get the scriptable executing the actual script, or null if the current
    * thread is not inside script evaluation.
    */
   public static ScriptScope getExecScriptable() {
      Stack<ScriptScope> stack = getThreadLocals().execScriptable.get();
      return stack.isEmpty() ? null : stack.peek();
   }

   public static boolean isScriptThread() {
      return getExecScriptable() != null;
   }

   public static void resetScriptThread() {
      getThreadLocals().execScriptable.remove();
   }

   /**
    * Record that the current thread acquired a script engine's execution lock outside
    * of script evaluation, e.g. condition filtering taking it before its own monitor
    * (bug #76918). Must be balanced with {@link #popHeldScriptLock()} in a finally
    * block, before the lock is released.
    */
   public static void pushHeldScriptLock(Lock lock) {
      getThreadLocals().heldScriptLocks.get().push(lock);
   }

   /**
    * Remove the most recent lock recorded by {@link #pushHeldScriptLock(Lock)}.
    */
   public static void popHeldScriptLock() {
      // the empty deque is kept, this runs for every condition filter moreRows()
      Deque<Lock> locks = getThreadLocals().heldScriptLocks.get();

      if(!locks.isEmpty()) {
         locks.pop();
      }
   }

   /**
    * Check if the current thread holds a script engine's execution lock, either
    * because it is inside script evaluation or because it recorded the lock with
    * {@link #pushHeldScriptLock(Lock)}. A thread holding the lock must not hand work
    * that may run a script to another thread and then wait for it.
    */
   public static boolean holdsScriptLock() {
      return isScriptThread() || !getThreadLocals().heldScriptLocks.get().isEmpty();
   }

   /**
    * Check if {@link #lendScriptLocks} would lend anything to the worker task.
    */
   public static boolean canLendScriptLocks(LendableReentrantLock.Borrower worker) {
      if(worker == null || !worker.isActive()) {
         return false;
      }

      Deque<Lock> held = getThreadLocals().heldScriptLocks.get();

      if(isScriptThread()) {
         for(Lock lock : held) {
            if(isLendableInScript(lock, held)) {
               return true;
            }
         }

         return false;
      }

      return !held.isEmpty() || hasBorrowedScriptLocks();
   }

   /**
    * Check if a lock recorded by {@link #pushHeldScriptLock(Lock)} may be lent from inside
    * script evaluation. The lock of an engine whose GraalJS context is in use on this thread
    * must never be lent, the context must not be entered by another thread. Every use of a
    * context holds its engine's lock without recording it, so a lock that this thread holds
    * only through its records is not the lock of such an engine, e.g. a worksheet engine
    * lock that a condition filter took on a thread running a viewsheet script (bug #77158).
    * A lock that is also held unrecorded, e.g. by the script evaluation itself, is not lent.
    */
   private static boolean isLendableInScript(Lock lock, Deque<Lock> held) {
      if(!(lock instanceof LendableReentrantLock)) {
         return false;
      }

      int records = 0;

      for(Lock heldLock : held) {
         if(heldLock == lock) {
            records++;
         }
      }

      int holds = ((LendableReentrantLock) lock).getHoldCount();
      return holds > 0 && holds == records;
   }

   /**
    * Check if the current thread runs a lens worker task that has been lent a script
    * engine lock. Such a worker lends the lock on to a worker it waits for itself, e.g.
    * with stacked async lenses.
    */
   private static boolean hasBorrowedScriptLocks() {
      LendableReentrantLock.Borrower task = LendableReentrantLock.Borrower.current();
      return task != null && !task.getLentLocks().isEmpty();
   }

   /**
    * Get how long a lens wait site should wait before checking again. A lens worker
    * task may be lent a script engine lock at any time while it waits for a nested
    * worker, so it checks often, to lend the lock on promptly and to give it back soon
    * after the lender reclaims it.
    */
   public static long getScriptLockWaitMillis(long millis) {
      return LendableReentrantLock.Borrower.current() != null ? Math.min(millis, 50) : millis;
   }

   /**
    * Lend the script engine locks held by the current thread (outside of script
    * evaluation) to a background worker task the current thread is about to wait for,
    * so the worker can run scripts and condition filters while this thread waits (bug
    * #76938). Inside script evaluation, only the recorded locks of engines whose context
    * is not in use on this thread are lent (see isLendableInScript, bug #77158). The
    * returned loan must be closed on this thread when the wait is over, outside of any
    * monitor the worker may need, and this thread must not use the script engine before
    * that.
    *
    * @param worker the worker task that is waited for.
    *
    * @return the loan, or {@link LendableReentrantLock#NO_LOAN} if nothing was lent.
    */
   public static LendableReentrantLock.Loan lendScriptLocks(LendableReentrantLock.Borrower worker) {
      if(!canLendScriptLocks(worker)) {
         return LendableReentrantLock.NO_LOAN;
      }

      java.util.List<LendableReentrantLock.Loan> loans = new ArrayList<>();
      Set<Lock> lent = Collections.newSetFromMap(new IdentityHashMap<>());
      Deque<Lock> held = getThreadLocals().heldScriptLocks.get();
      // inside script evaluation, only locks of engines not in use on this thread (bug #77158)
      boolean inScript = isScriptThread();
      // outermost first, loans are reclaimed in this order too, so a worker that takes
      // the locks in the same nesting order can always finish before being cut off
      Iterator<Lock> iter = held.descendingIterator();

      while(iter.hasNext()) {
         Lock lock = iter.next();

         if(lock instanceof LendableReentrantLock && lent.add(lock) &&
            ((LendableReentrantLock) lock).isHeldByCurrentThread() &&
            (!inScript || isLendableInScript(lock, held)))
         {
            loans.add(((LendableReentrantLock) lock).lend(worker));
         }
      }

      // locks lent to the worker task running on this thread (stacked async lenses):
      // take the lock as the borrower and lend it on as a nested loan. if the loan to
      // this task was revoked the lock can't be taken, and there is nothing to lend.
      // not from inside script evaluation, as before bug #77158
      LendableReentrantLock.Borrower task = LendableReentrantLock.Borrower.current();

      if(task != null && !inScript) {
         for(LendableReentrantLock lock : task.getLentLocks()) {
            if(lent.add(lock) && lock.tryLock()) {
               LendableReentrantLock.Loan loan = lock.lend(worker);
               loans.add(() -> {
                  loan.close();
                  lock.unlock();
               });
            }
         }
      }

      if(loans.isEmpty()) {
         return LendableReentrantLock.NO_LOAN;
      }

      // with several locks (nested sandboxes) the loans are closed in the order above. a
      // worker taking two of them in the opposite nesting order could deadlock with the
      // reclaim; that is theoretical, sandboxes are not known to nest that way
      return loans.size() == 1 ? loans.get(0) : () -> loans.forEach(LendableReentrantLock.Loan::close);
   }

   /**
    * Check if the script already threw the max number of errors specified by the
    * <code>script.max.errors</code> property
    */
   public static boolean errorsExceeded(Object error) {
      final String maxErrorProp = maxErrorsProperty.get();
      final Integer maxErrors = Tool.getIntegerData(maxErrorProp);

      if(maxErrors == null) {
         return false;
      }

      int errorCount = getThreadLocals().scriptErrors.get().getOrDefault(error, 0);

      if(errorCount == maxErrors) {
         LOG.warn("Script Max Errors Exceeded (error count: {})", maxErrors);
         getThreadLocals().scriptErrors.get().put(error, ++errorCount);
      }

      return errorCount > maxErrors;
   }

   /**
    * Create a new instance of an object. The class must be visible to scripts
    * according to the script class filter; the name is checked before the class
    * is loaded so a rejected class is never initialized. A class the script host
    * access denies by type is refused too, as {@code new (Java.type(cls))()} is.
    */
   public static Object newInstance(String cls) throws Exception {
      if(cls == null || cls.isBlank()) {
         throw new IllegalArgumentException("Class name is required");
      }

      Class<?> clazz =
         ScriptHostAccess.loadScriptVisibleClass(cls, JavaScriptEngine.class.getClassLoader());
      return clazz.getDeclaredConstructor().newInstance();
   }

   /**
    * Check if an object is an array.
    */
   public static boolean isArray(Object val) {
      return JSObject.isArray(val);
   }

   /**
    * get the index of an object in array.
    */
   public static int indexOf(Object arr, Object val) {
      arr = unwrap(arr);
      val = unwrap(val);

      if(!isArray(arr)) {
         return -1;
      }
      else {
         Object[] a = split(arr);

         for(int i = 0; i < a.length; i++) {
            if(val != null && val.equals(a[i])) {
               return i;
            }
         }
      }

      return -1;
   }

   /**
    * Check if an object is null.
    */
   public static boolean isNull(Object val) {
      return unwrap(val) == null;
   }

   /**
    * Check if an object is a date.
    */
   public static boolean isDate(Object val) {
      return getDate(val) != null;
   }

   /**
    * Check if an object is a number.
    */
   public static boolean isNumber(Object val) {
      return unwrap(val) instanceof Number;
   }

   /**
    * Format a date object into a string.
    */
   public static String formatDate(Object val, String fmtstr) {
      Date date = getDate(val);
      SimpleDateFormat fmt = Tool.createDateFormat(fmtstr, ThreadContext.getLocale());

      return (date != null) ? fmt.format(date) : "NaD";
   }

   /**
    * Format a number into a string.
    * @param round specify the rounding model. Use one of the following:
    * ROUND_UP, ROUND_DOWN, ROUND_CEILING, ROUND_FLOOR, ROUND_HALF_UP,
    * ROUND_HALF_DOWN, ROUND_HALF_EVEN, ROUND_UNNECESSARY. Control the
    * same behavior as BigDecimal.
    */
   public static String formatNumber(double num, String fmtstr, Object round) {
      DecimalFormat fmt = null;

      round = unwrap(round);

      if(round != null) {
         try {
            fmt = new RoundDecimalFormat(fmtstr);
            ((RoundDecimalFormat) fmt).setRoundingByName(round.toString());
         }
         catch(Exception ex) {
            LOG.warn("Failed to round number: " + fmtstr + ", " + round, ex);
         }
      }

      if(fmt == null) {
         fmt = new DecimalFormat(fmtstr);
      }

      // NumberFormat.format(double) is final and lets the JDK round the binary double of a
      // ROUND_HALF_EVEN "#,##0.###" pattern before RoundDecimalFormat can round the decimal
      // string, so use the overload RoundDecimalFormat overrides (Bug #78496)
      if(fmt instanceof RoundDecimalFormat) {
         return fmt.format(num, new StringBuffer(), new FieldPosition(0)).toString();
      }

      return fmt.format(num);
   }

   /**
    * Parse a string as a date.
    */
   public static Date parseDate(String str, Object opt) {
      if(str == null || "null".equals(str)) {
         return null;
      }

      opt = unwrap(opt);

      boolean parseTime = false;
      String fmt = null;

      if(opt instanceof Boolean) {
         parseTime = (Boolean) opt;
      }
      else if(opt instanceof String) {
         fmt = (String) opt;
      }

      if(fmt != null) {
         try {
            Map<String, DateFormat> fmts = getThreadLocals().dateFormats.get();
            DateFormat datefmt = fmts.get(fmt);

            if(datefmt == null) {
               fmts.put(fmt, datefmt = Tool.createDateFormat(fmt));
            }

            return datefmt.parse(str);
         }
         catch(Exception ex) {
            // Bug #11456, format "yyyy-MMM-dd" can not support some locale, for example
            // locale china.
            try {
               return Tool.createDateFormat(fmt, Locale.US).parse(str);
            }
            catch(Exception e) {
               LOG.warn("Failed to parse date " + str + " using format: " + fmt + ": " + e);
               return null;
            }
         }
      }
      else if(!parseTime) {
         try {
            return CoreTool.createDateFormat("MEDIUM").parse(str);
         }
         catch(Exception ex) {
            // If can't get proper format, use default format.
            try {
               DateTime dt = DateTime.parse(str, CoreTool.getDateTimeConfig());
               return dt.toDate();
            }
            catch(Exception e) {
               LOG.warn("Failed to parse date using default format: " + str + ": " + e);
               return null;
            }
         }
      }
      else {
         DateFormat df = CoreTool.setGregorianCalendar(DateFormat.getTimeInstance(DateFormat.LONG));

         try {
            return df.parse(str);
         }
         catch(Exception exl) {
            df = CoreTool.setGregorianCalendar(DateFormat.getTimeInstance(DateFormat.MEDIUM));
            try {
               return df.parse(str);
            }
            catch(Exception exm) {
               df = CoreTool.setGregorianCalendar(DateFormat.getTimeInstance(DateFormat.SHORT));

               try {
                  return df.parse(str);
               }
               catch(Exception exs) {
                  LOG.warn("Failed to parse date using SHORT format: " + str + ": " + exs);
                  return null;
               }
            }
         }
      }
   }

   /**
    * Add an interval to a date.
    */
   public static Date dateAdd(String interval, int amount, Object date) {
      interval = normalizeDateInterval(interval);
      Date dateVal = getDate(date);

      if(dateVal != null) {
         Calendar cal = CoreTool.calendar.get();
         int field = getDateInterval(interval);

         if(interval.equals("q")) {
            amount *= 3;
         }

         cal.setTime(dateVal);
         cal.add(field, amount);
         return cal.getTime();
      }

      return null;
   }

   /**
    * Calculate the difference of two dates on the specified interval.
    * Available interval include:
    *    yyyy   Year
    *    q      Quarter
    *    m      Month
    *    w      Week
    *    ws     Week
    *    y      Day
    *    d      Day
    *    h      Hour
    *    n      Minute
    *    s      Second
    */
   public static double dateDiff(String interval, Object date1, Object date2) {
      interval = normalizeDateInterval(interval);
      Date dateVal1 = getDate(date1);
      Date dateVal2 = getDate(date2);

      if(dateVal1 != null && dateVal2 != null) {
         final ZonedDateTime zonedDate1 = Instant.ofEpochMilli(dateVal1.getTime())
            .atZone(ZoneId.systemDefault());
         final ZonedDateTime zonedDate2 = Instant.ofEpochMilli(dateVal2.getTime())
            .atZone(ZoneId.systemDefault());

         // count days on the calendar SimpleDateFormat displays, java.time would use local
         // mean time before 1901 (bug #77450)
         if(interval.equals("y") || interval.equals("d") || interval.equals("w")) {
            return (CalcUtil.getLocalMillis(dateVal2, true) -
               CalcUtil.getLocalMillis(dateVal1, true)) / CalcUtil.DAY_MILLIS;
         }
         else if(interval.equals("ws") || interval.equals("ww")) {
            return (CalcUtil.getLocalMillis(dateVal2, true) -
               CalcUtil.getLocalMillis(dateVal1, true)) / (7 * CalcUtil.DAY_MILLIS);
         }
         else if(interval.equals("h")) {
            return zonedDate1.until(zonedDate2, ChronoUnit.HOURS);
         }
         else if(interval.equals("n")) {
            return zonedDate1.until(zonedDate2, ChronoUnit.MINUTES);
         }
         else if(interval.equals("s")) {
            return zonedDate1.until(zonedDate2, ChronoUnit.SECONDS);
         }
         else {
            GregorianCalendar cal1 = CoreTool.calendar.get();
            GregorianCalendar cal2 = CoreTool.calendar2.get();
            int field = getDateInterval(interval);

            cal1.setTime(dateVal1);
            cal2.setTime(dateVal2);

            if(interval.equals("yyyy")) {
               return cal2.get(field) - cal1.get(field);
            }
            else if(interval.equals("q")) {
               // count quarter boundaries crossed, like "m" and "yyyy" (bug #81467)
               int q1 = cal1.get(Calendar.YEAR) * 4 + cal1.get(Calendar.MONTH) / 3;
               int q2 = cal2.get(Calendar.YEAR) * 4 + cal2.get(Calendar.MONTH) / 3;
               return q2 - q1;
            }
            else if(interval.equals("m")) {
               return cal2.get(field) - cal1.get(field) +
                  (cal2.get(Calendar.YEAR) - cal1.get(Calendar.YEAR)) * 12;
            }
         }
      }

      return 0;
   }

   /**
    * Extract a date interval.
    */
   public static double datePart(String interval, Object date, boolean applyWeekStart) {
      return datePartForceWeekOfMonth(interval, date, applyWeekStart, -1);
   }

   /**
    * Extract a date interval.
    */
   public static double datePartForceWeekOfMonth(String interval, Object date,
                                                 boolean applyWeekStart,
                                                 int forceDcToDateWeekOfMonth)
   {
      interval = normalizeDateInterval(interval);

      if(forceDcToDateWeekOfMonth > 0 && "wm".equals(interval)) {
         return forceDcToDateWeekOfMonth;
      }

      Date dateVal = getDate(date);

      if(dateVal != null) {
         Calendar cal = CoreTool.calendar.get();
         int oldStart = cal.getFirstDayOfWeek();
         int minFirstWeek = cal.getMinimalDaysInFirstWeek();

         try {
            // CoreTool.calendar is a shared ThreadLocal that other callers leave mutated
            // (CalcDateTime.date() sets its first day and never restores it), so pin the
            // week start explicitly in both branches rather than inheriting whatever ran
            // earlier on this pooled thread. Without applyWeekStart the week parts here
            // have always been Sunday-based; that is now true of the WEEK_OF_MONTH reads
            // as well as the rewind, instead of half of each.
            cal.setFirstDayOfWeek(applyWeekStart ? Tool.getFirstDayOfWeek() : Calendar.SUNDAY);
            cal.setMinimalDaysInFirstWeek(7);
            cal.setTime(dateVal);

            // month of quarter
            switch(interval) {
               // month of quarter
            case "mq":
               return cal.get(Calendar.MONTH) % 3 + 1;
            // month of quarter of full week
            case "wmq":
               DateComparisonUtil.moveToWeekStart(cal);
               DateComparisonUtil.adjustCalendarByForceWM(cal, forceDcToDateWeekOfMonth);

               return cal.get(Calendar.MONTH) % 3 + 1;
            // week of quarter
            case "wq":
               return DateComparisonUtil.getWeekOfQuarter(cal, cal.getFirstDayOfWeek());
               // week of year
            case "wy":
               DateComparisonUtil.moveToWeekStart(cal);
               int weekOfMonth = cal.get(Calendar.WEEK_OF_MONTH);

               if(DateComparisonUtil.adjustCalendarByForceWM(cal, forceDcToDateWeekOfMonth)) {
                  weekOfMonth = forceDcToDateWeekOfMonth;
               }

               return (cal.get(Calendar.MONTH) + 1) * 10 + weekOfMonth;
           // day of quarter
            case "dq":
               int endDayOfYear = cal.get(Calendar.DAY_OF_YEAR);
               cal.add(Calendar.MONTH, -cal.get(Calendar.MONTH) % 3);
               cal.set(Calendar.DAY_OF_MONTH, 1);
               int startDayOfYear = cal.get(Calendar.DAY_OF_YEAR);

               return endDayOfYear - startDayOfYear + 1;
            case "q":
               int month = cal.get(Calendar.MONTH);
               return (month / 3) + 1;
            default:
               int field = getDateInterval(interval);

               if(field == GregorianCalendar.MONTH) {
                  return cal.get(field) + 1;
               }

               int val = cal.get(field);

               // if week-of-month is before the 1st week, it's the last week of previous month.
               if(val < 1 && "wm".equals(interval)) {
                  DateComparisonUtil.moveToWeekStart(cal);
                  val = cal.get(field);
               }

               return val;
            }
         }
         finally {
            cal.setFirstDayOfWeek(oldStart);
            cal.setMinimalDaysInFirstWeek(minFirstWeek);
         }
      }

      return 0;
   }

   /**
    * Load an image from resource. This method is called if it originates from
    * a script/expression.
    */
   public static Image getImageJS(Object img) {
      // use getImageJS only from js. (54833)
      if(isImageFunctionDisabled()) {
         return null;
      }

      return getImage(img);
   }

   /**
    * Check if the admin switch that disables the script image function
    * ({@code getImage}) is on.
    */
   private static boolean isImageFunctionDisabled() {
      return "true".equals(SreeEnv.getProperty(IMAGE_FUNCTION_DISABLED));
   }

   /**
    * Check if loading an image from a script-supplied URL or local file must be refused.
    * This is the case when the {@code javascript.getImageFunction.disabled} switch is
    * on and the caller runs inside a restricted script/expression. Every
    * script-reachable loader that turns a value into a URL fetch or a local file read
    * must honor it, not only the {@code getImage} script function (Bug #78490).
    * In-memory sources (data: URIs, ascii encoded images, byte arrays) and classpath
    * resources involve no fetch and stay allowed. Callers outside a script (rendering,
    * export) are not affected.
    */
   public static boolean isScriptImageLoadDisabled() {
      return FormulaContext.isRestricted() && isImageFunctionDisabled();
   }

   /**
    * Load an image from resource.
    */
   public static Image getImage(Object img) {
      Image image = null;
      ImageLocation iloc = null;
      img = unwrap(img);
      // only URL fetches and local file reads are refused (Bug #78490), encoded
      // strings and classpath resources are still loaded
      boolean loadDisabled = isScriptImageLoadDisabled();

      if(img instanceof URL && loadDisabled) {
         return null;
      }

      boolean imageavaliable = false;

      // string is a resource, or ascii encoded string
      if((img instanceof String) || (img instanceof URL)) {
         // try string as resource first
         InputStream input = null;

         try {
            if((img instanceof String) && img.toString().indexOf("://") > 0) {
               if(loadDisabled) {
                  return null;
               }

               iloc = new ImageLocation(".");
               iloc.setPath(img.toString());
               iloc.setPathType(ImageLocation.IMAGE_URL);
               img = new URL((String) img);
               input = ((URL) img).openStream();
            }
            else if(img instanceof String) {
               String str = (String) img;

               if(str.isEmpty()) {
                  return null;
               }

               File file = loadDisabled ? null : FileSystemService.getInstance().getFile(str);

               if(file != null && file.exists()) {
                  input = new FileInputStream(file);
                  iloc = new ImageLocation(".");
                  iloc.setPath(str);
                  iloc.setPathType(ImageLocation.FULL_PATH);
                  iloc.setLastModified(file.lastModified());
               }
               else {
                  input = JavaScriptEngine.class.getResourceAsStream(str);
                  iloc = new ImageLocation(".");
                  iloc.setPath(str);
                  iloc.setPathType(ImageLocation.RESOURCE);
               }
            }
            else {
               input = ((URL) img).openStream();
            }
         }
         catch(Throwable ex) {// ignore, may not be a resource
         }

         if(input != null) {
            // @by larryl, don't create an image here (memory issue). The image
            // can be used by MetaImage on demand with proper caching
            // @by stephenwebster, For Bug #33237
            // In order to prevent access to non image data, create the image from
            // end user on demand
            if(FormulaContext.isRestricted()) {
               if(iloc != null && iloc.getPath() != null &&
                  iloc.getPath().toLowerCase().endsWith(".svg"))
               {
                  // bug #652262, ImageIO (via Tool.getImage) does not support SVG
                  try {
                     image = SVGSupport.getInstance().getSVGImage(input);
                  }
                  catch(Exception e) {
                     LOG.warn("Failed to load SVG from {}", iloc.getPath(), e);
                     image = null;
                  }
               }
               else {
                  image = Tool.getImage(input);
               }
            }

            imageavaliable = true;

            try {
               input.close();
            }
            catch(Exception ex) {
               LOG.debug("Failed to close input stream", ex);
            }
         }
         else if(img instanceof String) {
            String str = (String) img;
            // check if it's ascii hex
            boolean hex = true;
            str = Tool.replace(str, "\n", "");

            // only check the first 100 for efficiency
            for(int i = 0; i < str.length() && i < 100; i++) {
               char ch = Character.toUpperCase(str.charAt(i));

               if(!Character.isDigit(ch) && (ch < 'A' || ch > 'F')) {
                  hex = false;
                  break;
               }
            }

            byte[] buf = null;

            if(hex) {
               buf = Encoder.decodeAsciiHex(str);
            }
            else {
               buf = Encoder.decodeAscii85(str);
            }

            image = Tool.getImage(new ByteArrayInputStream(buf));
         }
      }
      else if(img instanceof byte[]) {
         image = Tool.getImage(new ByteArrayInputStream((byte[]) img));
      }
      else if(img instanceof Image) {
         image = (Image) img;
      }

      boolean success = true;

      if(image != null) {
         success = Tool.waitForImage(image);
      }
      else if(!imageavaliable && iloc == null) {
         LOG.error("Failed to load image from script: " + img);
      }

      if(iloc != null) {
         try {
            MetaImage meta = new MetaImage(iloc);
            Image image0 = image;

            // @by stephenwebster, For Bug #33237
            // In order to prevent access to non image data by the end user
            // do not return a MetaImage object
            if(!FormulaContext.isRestricted()) {
               image = meta;
            }

            if(success) {
               meta.setImage(image0);
            }

            // @by billh, fix customer bug bug1312487574948
            // for invalid image location, return null rather than meta image
            // @by gregm fix bug1335822368895, do not override the MetaImage by
            // assigning MetaImage.getImage to image.
            if(!iloc.isImageExisting()) {
               return null;
            }

            if(image != null) {
               boolean val = Tool.waitForImage(image);
               image = !val ? null : image;
            }
         }
         catch(Exception ex) {
            LOG.error(
                        "Failed to load image from location: " + iloc, ex);
         }
      }

      return image;
   }

   /**
    * Trim a string on both ends.
    */
   public static String trim(String str) {
      return str.trim();
   }

   /**
    * Trim a string on left side.
    */
   public static String ltrim(String str) {
      int idx = 0;

      for(; idx < str.length(); idx++) {
         if(!Character.isSpace(str.charAt(idx))) {
            break;
         }
      }

      return (idx > 0) ? str.substring(idx) : str;
   }

   /**
    * Trim a string on right side.
    */
   public static String rtrim(String str) {
      int idx = str.length() - 1;

      for(; idx >= 0; idx--) {
         if(!Character.isSpace(str.charAt(idx))) {
            idx++;
            break;
         }
      }

      if(idx < 0) {
         return "";
      }

      return str.substring(0, idx);
   }

   /**
    * Split a string by a delimiter.
    */
   public static String[] split(String str, Object delim, Object count) {
      delim = unwrap(delim);
      if(delim == null) {
         delim = " ";
      }

      int iCount = -1;

      count = unwrap(count);
      if(count != null) {
         iCount = ((Number) count).intValue();
      }

      return (((String) delim).length() == 1) ?
         Tool.split(str, ((String) delim).charAt(0), iCount) :
         Tool.split(str, (String) delim, iCount);
   }

   /**
    * Print a message to the log.
    */
   public static void log(Object msg) {
      msg = unwrap(msg);

      if(msg instanceof Throwable) {
         Throwable ex = (Throwable) msg;
         LOG.warn(ex.getMessage(), ex);
      }
      else {
         LOG.info(String.valueOf(msg));
      }
   }

   /**
    * Show a message to user (only works for VS).
    */
   public static void alert(Object msg, Object level) {
      msg = unwrap(msg);

      if(level == null) {
         level = MessageCommand.Type.INFO;
      }
      else if(!(level instanceof MessageCommand.Type)) {
         level = unwrap(level);

         if(level instanceof String) {
            try {
               level = MessageCommand.Type.valueOf(((String) level).toUpperCase());
            }
            catch(Exception e) {
               level = MessageCommand.Type.INFO;
            }

            if(level == MessageCommand.Type.PROGRESS) {
               level = MessageCommand.Type.INFO;
            }
         }
         else {
            level = MessageCommand.Type.INFO;
         }
      }

      final UserMessage userMessage = new UserMessage(String.valueOf(msg), ((MessageCommand.Type) level).code());
      CoreTool.addUserMessage(userMessage);
   }

   /**
    * Show a message to user (only works for VS).
    */
   public static void confirm(String msg) {
      CoreTool.addConfirmMessage(msg);
   }

   /**
    * Get a Java date object from a date or a javascript date.
    */
   public static Date getDate(Object val) {
      val = unwrap(val);

      if(val instanceof Date) {
         return (Date) val;
      }

      return null;
   }

   /**
    * Canonical (VBScript-style) interval tokens accepted by dateAdd / dateDiff / datePart.
    * This is the UNION across all three functions; each still acts only on the subset that is
    * meaningful for it (e.g. mq/wmq/wq/wy/dq are datePart-only).
    */
   private static final Set<String> VALID_DATE_INTERVALS = Set.of(
      "yyyy", "q", "m", "y", "d", "w", "ww", "ws", "wm",
      "h", "n", "s", "mq", "wmq", "wq", "wy", "dq");

   /**
    * Full-word (and common long-form) aliases → canonical short interval token. Lets a caller
    * write the natural word — e.g. "day", which matches the vocabulary the external service's own
    * dateGroupLevel uses — instead of the VBScript short code. NOTE: "week"/"weeks" map to "ww"
    * (a real calendar week), NOT the short "w", which dateDiff counts as DAYS.
    */
   private static final Map<String, String> DATE_INTERVAL_ALIASES = Map.ofEntries(
      Map.entry("year", "yyyy"), Map.entry("years", "yyyy"), Map.entry("yr", "yyyy"),
      Map.entry("quarter", "q"), Map.entry("quarters", "q"),
      Map.entry("month", "m"), Map.entry("months", "m"),
      Map.entry("week", "ww"), Map.entry("weeks", "ww"),
      Map.entry("day", "d"), Map.entry("days", "d"),
      Map.entry("hour", "h"), Map.entry("hours", "h"), Map.entry("hr", "h"),
      Map.entry("minute", "n"), Map.entry("minutes", "n"), Map.entry("min", "n"),
      Map.entry("second", "s"), Map.entry("seconds", "s"), Map.entry("sec", "s"));

   /**
    * Normalize a date interval token for {@link #dateAdd}, {@link #dateDiff} and
    * {@link #datePartForceWeekOfMonth}: trims + lower-cases it, maps a full-word alias
    * (e.g. {@code "day" -> "d"}) to its canonical VBScript short token, and validates the result.
    *
    * <p>An unrecognized interval used to be handled SILENTLY — {@code dateDiff} fell through to
    * {@code return 0} and {@code getDateInterval} defaulted to {@code DAY_OF_YEAR} — so a caller
    * that wrote the natural full word (e.g. {@code dateDiff("day", d1, d2)}) got a
    * plausible-but-wrong result (always 0) with no error at all. It now (a) accepts the full word
    * and (b) fails loud on a genuinely unknown token, so a typo or wrong vocabulary surfaces
    * instead of silently corrupting the computation.
    */
   private static String normalizeDateInterval(String interval) {
      if(interval == null) {
         throw new IllegalArgumentException(
            "date interval is required; use one of: d/day, ww/week, m/month, q/quarter, " +
            "yyyy/year, h/hour, n/minute, s/second");
      }

      String token = interval.trim().toLowerCase();
      token = DATE_INTERVAL_ALIASES.getOrDefault(token, token);

      if(!VALID_DATE_INTERVALS.contains(token)) {
         throw new IllegalArgumentException(
            "Unknown date interval '" + interval + "'. Use one of: d/day, ww/week, m/month, " +
            "q/quarter, yyyy/year, h/hour, n/minute, s/second " +
            "(or the datePart-only tokens wm, mq, wmq, wq, wy, dq).");
      }

      return token;
   }

   /**
    * Converts date interval value to calendar field.
    */
   private static int getDateInterval(String interval) {
      int field = GregorianCalendar.DAY_OF_YEAR;

      if(interval.equals("yyyy")) {
         field = GregorianCalendar.YEAR;
      }
      else if(interval.equals("q")) {
         field = GregorianCalendar.MONTH;
      }
      else if(interval.equals("m")) {
         field = GregorianCalendar.MONTH;
      }
      else if(interval.equals("y")) {
         field = GregorianCalendar.DAY_OF_YEAR;
      }
      else if(interval.equals("d")) {
         field = GregorianCalendar.DAY_OF_MONTH;
      }
      else if(interval.equals("w")) {
         field = GregorianCalendar.DAY_OF_WEEK;
      }
      else if(interval.equals("ww")) {
         field = GregorianCalendar.WEEK_OF_YEAR;
      }
      else if(interval.equals("wm")) {
         field = GregorianCalendar.WEEK_OF_MONTH;
      }
      else if(interval.equals("h")) {
         field = GregorianCalendar.HOUR;
      }
      else if(interval.equals("n")) {
         field = GregorianCalendar.MINUTE;
      }
      else if(interval.equals("s")) {
         field = GregorianCalendar.SECOND;
      }

      return field;
   }

   /**
    * Get string object from a number or a javascript number.
    */
   public static String numberToString(Object val) {
      Object nval = unwrap(val);

      if(nval instanceof Number) {
         return Tool.toString(nval);
      }

      return val == null ? null : val.toString();
   }

   /**
    * Unwrapp a wrapper.
    */
   public static Object unwrap(Object obj) {
      return ScriptUtil.unwrap(obj);
   }

   /**
    * Split string into string array.
    */
   public static String[] splitStr(Object str) {
      return JSObject.splitStr(str);
   }

   /**
    * Split an object into an array.
    */
   public static Object[] split(Object str) {
      return JSObject.split(str);
   }

   /**
    * Add a JS object to the end of a scope's lookup chain.
    *
    * <p>Under GraalJS, unqualified name resolution walks the
    * {@link ScriptScope#getParentScope()} chain (see BindingRootProxy), which
    * replaces the Rhino prototype chain. This appends {@code jsobj} at the end
    * of {@code scope}'s parent chain so the two cooperating scopes (e.g. a
    * viewsheet scope and its worksheet {@code AssetQueryScope}) resolve each
    * other's members. The terminal scope must be a {@link DynamicScope}
    * (the only scopes chained this way); otherwise this is a no-op. A
    * duplicate/cycle guard prevents re-adding {@code jsobj} or forming a loop.
    */
   public static void addToPrototype(Object scope, Object jsobj) {
      if(!(scope instanceof ScriptScope) || !(jsobj instanceof ScriptScope)) {
         return;
      }

      ScriptScope start = (ScriptScope) scope;
      ScriptScope obj = (ScriptScope) jsobj;

      if(start == obj) {
         return;
      }

      // if jsobj's own chain already leads back to scope, appending scope -> jsobj
      // would close a loop; bail out
      for(ScriptScope s = obj; s != null; s = s.getParentScope()) {
         if(s == start) {
            return;
         }
      }

      // walk to the end of the parent chain, bailing out if jsobj is already
      // present (already added, or would create a cycle)
      ScriptScope target = start;

      while(target.getParentScope() != null) {
         if(target.getParentScope() == obj) {
            return;
         }

         target = target.getParentScope();
      }

      if(target instanceof DynamicScope) {
         ((DynamicScope) target).setParentScope(obj);
      }
   }

   public static void setOnClickScript(boolean value) {
      getThreadLocals().onClickScript.set(value);
   }

   public static boolean isOnClickScript() {
      return getThreadLocals().onClickScript.get();
   }

   private static ThreadLocals getThreadLocals() {
      return ConfigurationContext.getContext().computeIfAbsent(THREAD_LOCALS, k -> new ThreadLocals());
   }

   private static SreeEnv.Value maxErrorsProperty = new SreeEnv.Value("script.max.errors", 30000);

   private static final Logger LOG = LoggerFactory.getLogger(JavaScriptEngine.class);
   private static final String IMAGE_FUNCTION_DISABLED = "javascript.getImageFunction.disabled";

   private static final String THREAD_LOCALS = JavaScriptEngine.class.getName() + ".threadLocals";

   private static final class ThreadLocals {
      private final ThreadLocal<Map<Object, Integer>> scriptErrors =
         ThreadLocal.withInitial(HashMap::new);
      private final ThreadLocal<Map<String, DateFormat>> dateFormats =
         ThreadLocal.withInitial(ConcurrentHashMap::new);
      private final ThreadLocal<Boolean> onClickScript = ThreadLocal.withInitial(() -> Boolean.FALSE);
      // dedicated stack of scopes for the actively-executing script; drives
      // isScriptThread()/getExecScriptable(). Pushed/popped only around actual
      // script evaluation (see GraalJavaScriptEngine.exec).
      private final ThreadLocal<Stack<ScriptScope>> execScriptable =
         ThreadLocal.withInitial(Stack::new);
      // script engine locks held outside of script evaluation (see pushHeldScriptLock)
      private final ThreadLocal<Deque<Lock>> heldScriptLocks =
         ThreadLocal.withInitial(ArrayDeque::new);
   }
}
