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
package inetsoft.uql.util.filereader;

import inetsoft.uql.XQuery;
import inetsoft.uql.XTableNode;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.schema.XTypeNode;
import inetsoft.uql.text.TextOutput;

import java.io.*;

/**
 * Text file reader for delimited text files.
 *
 * @author InetSoft Technology
 * @since  11.0
 */
public class DelimitedFileReader implements TextFileReader {
   /**
    * The number of data rows the column types are taken from when a file's columns are loaded,
    * the same bound the Excel readers use.
    */
   public static final int TYPE_ROWS = 50000;

   /**
    * Creates a new instance of <tt>DelimitedFileReader</tt>.
    */
   public DelimitedFileReader() {
      // default constructor
   }

   /**
    * {@inheritDoc}
    */
   @Override
   public XTableNode read(InputStream input, String encoding, XQuery query,
                          TextOutput output, int rows, int columns, boolean firstRowHeader,
                          String delimiter, boolean removeQuote)
           throws Exception
   {
      if(output.getFileType() != TextFileType.DELIMITED) {
         throw new IllegalArgumentException("Wrong file type");
      }

      BufferedReader reader = null;

      if(encoding == null) {
         reader = new BufferedReader(new InputStreamReader(input));
      }
      else {
         reader = new BufferedReader(new InputStreamReader(input, encoding));
      }

      return new DelimitedTableNode(reader, query, columns, rows,
              firstRowHeader, delimiter, removeQuote);
   }

   /**
    * Imports meta-data for the text file based on the header row(s).
    *
    * @param input    the input stream to read.
    * @param encoding the character encoding of the file.
    * @param output   the query output specification.
    * @param isCSV   the flag to determine whether use TextUtil to read file.
    *
    * @return the result set meta-data.
    *
    * @throws Exception if the file could not be read.
    */
   public XTypeNode importHeader(InputStream input, String encoding,
      TextOutput output, boolean isCSV) throws Exception
   {
      return importHeader(input, encoding, output, isCSV, false);
   }

   /**
    * Imports meta-data for the text file based on the header row(s). The type of each column is
    * taken from the first data row only.
    *
    * @param input    the input stream to read.
    * @param encoding the character encoding of the file.
    * @param output   the query output specification.
    * @param isCSV   the flag to determine whether use TextUtil to read file.
    *
    * @return the result set meta-data.
    *
    * @throws Exception if the file could not be read.
    */
   public XTypeNode importHeader(InputStream input, String encoding,
      TextOutput output, boolean isCSV, boolean isTxt) throws Exception
   {
      return importHeader(input, encoding, output, isCSV, isTxt, 1);
   }

   /**
    * Imports meta-data for the text file based on the header row(s). The type of each column is
    * merged from the values of up to <tt>typeRows</tt> data rows (the first line counts as a data
    * row when the file has no header row), see {@link ColumnTypeMerger}.
    *
    * @param input    the input stream to read.
    * @param encoding the character encoding of the file.
    * @param output   the query output specification.
    * @param isCSV    the flag to determine whether use TextUtil to read file.
    * @param isTxt    <tt>true</tt> if the file is read as a txt file.
    * @param typeRows the maximum number of data rows the column types are taken from, e.g.
    *                 {@link #TYPE_ROWS}.
    *
    * @return the result set meta-data.
    *
    * @throws Exception if the file could not be read.
    */
   public XTypeNode importHeader(InputStream input, String encoding,
      TextOutput output, boolean isCSV, boolean isTxt, int typeRows) throws Exception
   {
      typeRows = Math.max(1, typeRows);
      XTypeNode meta = new XTypeNode("table");
      BufferedReader reader = null;

      if(encoding == null) {
         reader = new BufferedReader(new InputStreamReader(input));
      }
      else {
         // consume file's bom header which encode is utf8
         if("UTF8".equals(encoding)) {
            input = new PushbackInputStream(input, 3);
            byte[] bom = new byte[3];
            int len = input.read(bom, 0, 3);

            if(!(len == 3 && bom[0] == (byte)0xEF && bom[1] == (byte)0xBB
               && bom[2] == (byte)0xBF))
            {
               ((PushbackInputStream) input).unread(bom);
            }
         }

         reader = new BufferedReader(new InputStreamReader(input, encoding));
      }

      DelimitedFileInfo headerInfo = (DelimitedFileInfo) output.getHeaderInfo();
      DelimitedFileInfo firstInfo = headerInfo != null ? headerInfo
         : (DelimitedFileInfo) output.getBodyInfo();
      String firstDelimiter = firstInfo == null ? null : firstInfo.getDelimiter();
      String fline = TextUtil.readDelimitedRecord(reader, firstDelimiter);

      if(fline != null) {
         DelimitedFileInfo info = (DelimitedFileInfo) output.getHeaderInfo();

         if(output.getHeaderInfo() != null) {
            String[] names = TextUtil.split(fline, info.getDelimiter(), true,
                                            info.isRemoveQuotation());

            for(int i = 0; i < names.length; i++) {
               if(names[i] != null) {
                  names[i] = names[i].trim();

                  // txt do not support newline.
                  if(isTxt) {
                     names[i] = names[i].replaceAll("\r\n", " ");
                     names[i] = names[i].replaceAll("\n", " ");
                  }
                  else if(isCSV) {
                     names[i] = CSVLoader.toValidHeader(names[i]);
                  }

                  names[i] = TextUtil.createValidHeaderName(names[i]);
               }
            }

            DelimitedFileInfo bodyInfo = (DelimitedFileInfo) output.getBodyInfo();
            ColumnTypeMerger merger = new ColumnTypeMerger(names.length);

            for(int r = 0; r < typeRows && !merger.isAllString(); r++) {
               String line = TextUtil.readDelimitedRecord(reader, bodyInfo.getDelimiter());

               if(line == null) {
                  break;
               }

               String[] row = TextUtil.split(line, bodyInfo.getDelimiter(), true,
                  bodyInfo.isRemoveQuotation());

               // a row shorter than the header gives no evidence for its missing cells
               for(int i = 0; i < names.length && i < row.length; i++) {
                  merger.add(i, row[i] == null ? null : row[i].trim());
               }
            }

            for(int i = 0; i < names.length; i++) {
               TextUtil.TypeFormat typeFormat = merger.getTypeFormat(i);
               XTypeNode col = XSchema.createPrimitiveType(typeFormat.getType());
               col.setName(names[i]);
               col.setFormat(typeFormat.getFormat());
               meta.addChild(col);
            }
         }
         else {
            DelimitedFileInfo bodyInfo = (DelimitedFileInfo) output.getBodyInfo();
            String[] cols = TextUtil.split(fline, bodyInfo.getDelimiter(), true,
               bodyInfo.isRemoveQuotation());
            ColumnTypeMerger merger = new ColumnTypeMerger(cols.length);
            String[] row = cols;

            // the first line is a data row too
            for(int r = 0; ; ) {
               for(int i = 0; i < cols.length && i < row.length; i++) {
                  String value = row[i];

                  if(value != null) {
                     value = value.trim();

                     if(bodyInfo.isRemoveQuotation()) {
                        value = TextUtil.stripOffQuote(value);
                     }
                  }

                  merger.add(i, value);
               }

               if(++r >= typeRows || merger.isAllString()) {
                  break;
               }

               String line = TextUtil.readDelimitedRecord(reader, bodyInfo.getDelimiter());

               if(line == null) {
                  break;
               }

               row = TextUtil.split(line, bodyInfo.getDelimiter(), true,
                  bodyInfo.isRemoveQuotation());
            }

            for(int i = 0; i < cols.length; i++) {
               TextUtil.TypeFormat typeFormat = merger.getTypeFormat(i);
               XTypeNode col = XSchema.createPrimitiveType(typeFormat.getType());
               col.setName(TextUtil.createColumnName(i));
               col.setFormat(typeFormat.getFormat());
               meta.addChild(col);
            }
         }
      }

      return meta;
   }

   /**
    * {@inheritDoc}
    */
   @Override
   public XTypeNode importHeader(InputStream input, String encoding,
                                 TextOutput output, int rowLimit, int colLimit) throws Exception
   {
      return importHeader(input, encoding, output, true);
   }

   private static final class DelimitedTableNode extends TextTableNode {
      public DelimitedTableNode(BufferedReader reader, XQuery query,
                                int columnCount, int maxRows,
                                boolean firstRowHeader, String delimiter,
                                boolean removeQuote)
            throws Exception
      {
         super(reader, query, columnCount, maxRows, firstRowHeader,
               delimiter, removeQuote);
         this.delimiter = delimiter;
      }

      @Override
      protected String[] parseRow(String line, XQuery query,
				  String delimiter, boolean removeQuote) 
      {
         if(delimiter == null) {
            delimiter = "\n";
         }

         return TextUtil.split(line, delimiter, true, removeQuote);
      }

      @Override
      protected String readLine() throws Exception {
         return isCSV() ? TextUtil.readCSVLine(reader)
            : TextUtil.readDelimitedRecord(reader, delimiter);
      }

      private final String delimiter;
   }
}
