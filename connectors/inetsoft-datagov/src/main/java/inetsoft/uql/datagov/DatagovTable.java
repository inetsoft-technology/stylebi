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
package inetsoft.uql.datagov;

import inetsoft.report.internal.table.TableFormat;
import inetsoft.uql.XMetaInfo;
import inetsoft.uql.XTableNode;
import inetsoft.uql.util.filereader.TextUtil;
import inetsoft.util.Tool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.json.*;
import java.text.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAccessor;
import java.util.*;

/**
 * A class to map the data from a Data.gov query to a table. The logic for this
 * structure is very similar to JsonTable, however, there is no need to
 * support multi-Array expansion as the original data structure is a
 * multi-dimensional array.
 */
class DatagovTable extends XTableNode {
   /**
    * Creates a new instance of <tt>DatagovTable</tt>.
    *
    * @param json the JSON data.
    * @param queryRows the maximum number of rows to process for the query.
    */
   DatagovTable(JsonObject json, int queryRows, DatagovQuery query) {
      maxRows = queryRows;
      parseMetaData(json);
      parseData(json, query);
   }

   /**
    * Parses the meta-data portion of the JSON data.
    *
    * @param json the JSON data.
    */
   private void parseMetaData(JsonObject json) {
      JsonArray columns = json.getJsonObject("meta").getJsonObject("view")
         .getJsonArray("columns");
      types = new Class[columns.size()];
      dataGovTypes = new String[columns.size()];
      epochSeconds = new boolean[columns.size()];
      floatingDate = new boolean[columns.size()];

      for(int i = 0; i < columns.size(); i++) {
         String name =
            columns.getJsonObject(i).getJsonString("name").getString();
         String jsonClass =
            columns.getJsonObject(i).getJsonString("dataTypeName").getString();
         names.add(name);
         dataGovTypes[i] = jsonClass;
         epochSeconds[i] = DatagovCatalog.isEpochSecondsColumn(jsonClass, columns.getJsonObject(i),
                                                               name);
         floatingDate[i] = "date".equals(jsonClass);
         // the declared type drives the column type even when every value is null or no row
         // came back, so it always agrees with the catalog
         types[i] = epochSeconds[i] ? Date.class : getClassName(jsonClass);
      }
   }

   /**
    * Parses the data values from the JSON data.
    *
    * @param json the JSON data.
    */
   private void parseData(JsonObject json, DatagovQuery query) {
      JsonArray dataArray = json.getJsonArray("data");
      int dataArraySize = maxRows <= 0 ? dataArray.size() : maxRows;
      dataArraySize = dataArraySize > dataArray.size() ? dataArray.size() : dataArraySize;
      data = new Object[dataArraySize][];
      declaredTypes = new Class[names.size()];

      for(int j = 0; j < declaredTypes.length; j++) {
         String columnType = query.getColumnType(names.get(j));

         if(columnType != null) {
            // values of this column are converted with transform(), so the column type must
            // follow the worksheet column type and not the Socrata metadata type
            declaredTypes[j] = Tool.getDataClass(columnType);
         }
      }

      for(int i = 0; i < dataArraySize; i++) {
         data[i] = new Object[names.size()];
         JsonArray colArray = dataArray.getJsonArray(i);

         for(int j = 0; j < names.size(); j++) {
            data[i][j] = epochSeconds[j]
               ? parseEpochSeconds(colArray.get(j), floatingDate[j])
               : parseValueType(colArray.get(j), types[j], dataGovTypes[j]);

            if(query.getColumnType((names.get(j))) != null)
            {
               data[i][j] = transform(query, names.get(j), data[i][j]);
            }
         }
      }
   }

   /**
    * Gets the Java class that corresponds to the specified JSON type.
    *
    * @param jsonType the JSON type name.
    *
    * @return the Java class.
    */
   private Class getClassName(String jsonType) {
      if("number".equals(jsonType) || "percent".equals(jsonType) ||
         "money".equals(jsonType))
      {
         return Double.class;
      }
      else if("calendar_date".equals(jsonType) || isTimestampType(jsonType)) {
         return Date.class;
      }
      else if("checkbox".equals(jsonType)) {
         return Boolean.class;
      }

      return String.class;
   }

   /**
    * Parses a value from a JSON representation.
    *
    * @param val the JSON value to parse.
    * @param javaType  the Java type of the value.
    * @param dataGovType  the data-gov meta-data type.
    *
    * @return the parsed value.
    */
   private Object parseValueType(JsonValue val, Class javaType,
                                 String dataGovType)
   {
      if(val == null || val.getValueType() == JsonValue.ValueType.NULL) {
         return null;
      }

      JsonValue.ValueType valtype = val.getValueType();
      String valStr = TextUtil.stripOffQuote(val.toString());
      Object jsonValue = valStr;

      switch(valtype) {
      case ARRAY:
         JsonArray array = (JsonArray) val;

         if("location".equals(dataGovType)) {
            // Socrata legacy location: [human_address, latitude, longitude, ...]
            String lat = arrayElement(array, 1);
            String lon = arrayElement(array, 2);
            jsonValue = lat == null || lon == null ? null : "(" + lat + ", " + lon + ")";
         }
         else if("phone".equals(dataGovType) || "url".equals(dataGovType)) {
            // phone: [number, type]; url: [url, description]
            jsonValue = arrayElement(array, 0);
         }
         else {
            jsonValue = valStr;
         }

         break;
      case NUMBER:
         jsonValue = ((JsonNumber) val).bigDecimalValue();
         break;
      case TRUE:
         jsonValue = Boolean.TRUE;
         break;
      case FALSE:
         jsonValue = Boolean.FALSE;
         break;
      default:
         if(isTimestampType(dataGovType)) {
            jsonValue = parseTimestamp(valStr);
         }
         else if(Date.class.isAssignableFrom(javaType)) {
            if(valtype == JsonValue.ValueType.NULL) {
               // keep a null date null so the column type still follows the declared type
               return null;
            }

            valStr = valStr.replace("T", " ");

            try {
               synchronized(formatter) { // SimpleDateFormat is not thread-safe
                  jsonValue = formatter.parse(valStr);
               }
            }
            catch(ParseException pex) {
               //ignore exception and just return the String version of the date.
               jsonValue = valStr;
            }
         }
         else if(Double.class.isAssignableFrom(javaType) &&
            ("money".equals(dataGovType) || "percent".equals(dataGovType) ||
             "number".equals(dataGovType)))
         {
            if("null".equals(valStr)) {
               jsonValue = null;
            }
            else {
               try {
                  jsonValue = Double.parseDouble(valStr);
               }
               catch(NumberFormatException nfe) {
                  LOG.error("Invalid Number value: " + valStr +
                     " For Data.Gov type: " + dataGovType, nfe);
                  jsonValue = null;
               }
            }
         }
      }

      return jsonValue;
   }

   /**
    * Converts Socrata epoch seconds to a date-time, the type the catalog reports for these
    * columns. A Socrata {@code date} is a floating calendar value Socrata stores as UTC midnight,
    * so it is read as that wall-clock time in the server zone, as {@code calendar_date} and
    * {@code floating_timestamp} are; the system {@code created_at}/{@code updated_at} are real
    * instants (SODA sends them with a zone offset) and stay exact instants.
    *
    * @return the instant, null for a JSON null, or the original text if it is not a number.
    */
   private static Object parseEpochSeconds(JsonValue val, boolean floating) {
      if(val == null || val.getValueType() == JsonValue.ValueType.NULL) {
         return null;
      }

      if(val.getValueType() == JsonValue.ValueType.NUMBER) {
         long millis = ((JsonNumber) val).bigDecimalValue().multiply(MILLIS).longValue();

         if(floating) {
            LocalDateTime wall = LocalDateTime.ofEpochSecond(
               Math.floorDiv(millis, 1000L), (int) Math.floorMod(millis, 1000L) * 1_000_000,
               ZoneOffset.UTC);
            return Date.from(wall.atZone(ZoneId.systemDefault()).toInstant());
         }

         return new Date(millis);
      }

      return TextUtil.stripOffQuote(val.toString());
   }

   /**
    * Gets an element of a JSON array as plain text.
    *
    * @return the text, or null if the element is missing or a JSON null.
    */
   private static String arrayElement(JsonArray array, int index) {
      if(index >= array.size()) {
         return null;
      }

      JsonValue elem = array.get(index);

      if(elem == null || elem.getValueType() == JsonValue.ValueType.NULL) {
         return null;
      }

      if(elem.getValueType() == JsonValue.ValueType.STRING) {
         return ((javax.json.JsonString) elem).getString();
      }

      return elem.toString();
   }

   private static boolean isTimestampType(String dataGovType) {
      return "floating_timestamp".equals(dataGovType) ||
         "fixed_timestamp".equals(dataGovType);
   }

   /**
    * Parses an ISO-8601 timestamp. Text without an offset (floating_timestamp) is read in
    * the server time zone; text with an offset or "Z" (fixed_timestamp) is an exact instant.
    *
    * @return the parsed date, null for a null value, or the original text if unparseable.
    */
   private static Object parseTimestamp(String valStr) {
      if(valStr == null || "null".equals(valStr)) {
         return null;
      }

      try {
         TemporalAccessor parsed = TIMESTAMP_PARSER.parseBest(
            valStr.trim(), OffsetDateTime::from, LocalDateTime::from);

         if(parsed instanceof OffsetDateTime) {
            return Date.from(((OffsetDateTime) parsed).toInstant());
         }

         return Date.from(((LocalDateTime) parsed).atZone(ZoneId.systemDefault()).toInstant());
      }
      catch(DateTimeException ex) {
         LOG.debug("Unparseable Data.gov timestamp: {}", valStr);
         return valStr;
      }
   }

   private Object transform(DatagovQuery query, String header, Object oldValue) {
      final String columnType = query.getColumnType(header);

      if(columnType == null) {
         return oldValue;
      }

      final String formatType = query.getColumnFormat(header);
      final String formatExtent = query.getColumnFormatExtent(header);

      Format fmt = null;

      if(formatType != null) {
         fmt = TableFormat.getFormat(formatType, formatExtent);
      }

      try {
         return Tool.transform(oldValue, columnType, fmt, false);
      }
      catch(Exception e) {
         LOG.debug("Failed to parse number: {}", oldValue, e);
         return null;
      }
   }

   @Override
   public synchronized boolean next() {
      return ++curr < data.length;
   }

   @Override
   public synchronized boolean rewind() {
      curr = -1;
      return true;
   }

   @Override
   public boolean isRewindable() {
      return true;
   }

   @Override
   public int getColCount() {
      return names.size();
   }

   @Override
   public String getName(int col) {
      return names.get(col);
   }

   @Override
   public Class getType(int col) {
      if(data.length > 0 && data[0][col] != null) {
         return data[0][col].getClass();
      }
      else if(declaredTypes != null && declaredTypes[col] != null) {
         return declaredTypes[col];
      }
      else {
         return types[col];
      }
   }

   @Override
   public synchronized Object getObject(int col) {
      return data[curr][col];
   }

   @Override
   public XMetaInfo getXMetaInfo(int col) {
      return null;
   }

   private int maxRows;
   private final SimpleDateFormat formatter =
      Tool.createGregorianDateFormat("yyyy-MM-dd HH:mm:ss");
   private List<String> names = new ArrayList<>();
   private Object[][] data;
   private Class[] types;
   private Class[] declaredTypes;
   private int curr = -1;
   private String[] dataGovTypes;
   private boolean[] epochSeconds;
   private boolean[] floatingDate;
   private static final java.math.BigDecimal MILLIS = java.math.BigDecimal.valueOf(1000);
   private static final DateTimeFormatter TIMESTAMP_PARSER = DateTimeFormatter.ISO_DATE_TIME;
   private static final Logger LOG = LoggerFactory.getLogger(DatagovTable.class.getName());
}
