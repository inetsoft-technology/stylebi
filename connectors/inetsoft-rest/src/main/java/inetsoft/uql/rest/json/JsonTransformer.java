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
package inetsoft.uql.rest.json;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.jayway.jsonpath.*;
import com.jayway.jsonpath.spi.json.JacksonJsonProvider;
import com.jayway.jsonpath.spi.json.JsonProvider;
import inetsoft.sree.SreeEnv;
import inetsoft.uql.rest.InputTransformer;
import inetsoft.util.CoreTool;
import inetsoft.util.FileSystemService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.*;

/**
 * Class which uses JsonPath to transform JSON sources into java objects.
 */
public class JsonTransformer implements InputTransformer {
   public JsonTransformer() {
      this.parseContext = createJsonPath();
   }

   public static JsonProvider getJsonProvider() {
      return jsonProvider;
   }

   @Override
   public Object transform(InputStream input, String path) {
      try {
         final JsonParser parser = createParser(fixInput(input));
         final Object first = readFirstValue(parser);

         if(isResultsObject(first)) {
            return parseContext.parse(readJson(parser, first)).read(path);
         }

         Object value = readValues(parser, first);
         return value == null ? null : parseContext.parse(value).read(path);
      }
      catch(IllegalArgumentException e) {
         // Server response returned a null value
         return null;
      }
   }

   @Override
   public Object transform(Object obj, String path) {
      try {
         if(obj instanceof String) {
            return parseContext.parse((String) obj).read(path);
         }

         return parseContext.parse(obj).read(path);
      }
      catch(IllegalArgumentException e) {
         // Server response returned a null value
         return null;
      }
   }

   @Override
   public Object transform(InputStream input) {
      try {
         final JsonParser parser = createParser(fixInput(input));
         final Object first = readFirstValue(parser);

         if(isResultsObject(first)) {
            return parseContext.parse(readJson(parser, first)).json();
         }

         return readValues(parser, first);
      }
      catch(IllegalArgumentException e) {
         // Server response returned a null value
         return null;
      }
   }

   /**
    * Creates the parser that reads the body, the same way {@link #readValues} always did.
    */
   private static JsonParser createParser(InputStream input) {
      final ObjectMapper mapper = ((JacksonJsonProvider) jsonProvider).getObjectMapper();

      try {
         return mapper.getFactory().createParser(input);
      }
      catch(IOException e) {
         throw new InvalidJsonException(e);
      }
   }

   /**
    * Reads the first top-level value of the body, once. A "results" object (an InfluxDB v1
    * response) is then merged with the rest of the body by {@link #readJson}; any other first value
    * is followed by {@link #readValues}. If the first value cannot be read the parser is closed, as
    * the try-with-resources of readValues always did.
    */
   private static Object readFirstValue(JsonParser parser) {
      final ObjectMapper mapper = ((JacksonJsonProvider) jsonProvider).getObjectMapper();

      try {
         Object first;

         try {
            // an empty body fails here, as it always did, with "No content to map"
            first = mapper.readValue(parser, Object.class);
         }
         catch(IOException e) {
            throw new InvalidJsonException(e);
         }

         return first;
      }
      catch(Throwable t) {
         try {
            parser.close();
         }
         catch(Throwable c) {
            t.addSuppressed(c);
         }

         throw t;
      }
   }

   /**
    * Reads the response body. A body with a single top-level JSON value is returned as that value.
    * A JSON Lines (or concatenated JSON) body, i.e. two or more top-level values that are all
    * objects or arrays, is returned as a list of those values. Anything else after the first value
    * is ignored, as before, but is reported so that the truncation is not silent.
    * The first value has already been read by {@link #readFirstValue}.
    *
    * @return the parsed value, null if the body is the JSON value null.
    */
   private Object readValues(JsonParser parser, Object first) {
      final ObjectMapper mapper = ((JacksonJsonProvider) jsonProvider).getObjectMapper();

      try(parser) {
         final List<Object> values = new ArrayList<>();
         values.add(first);
         boolean containers = isContainer(first);
         String problem = null;

         try {
            while(parser.nextToken() != null) {
               final Object value = mapper.readValue(parser, Object.class);

               if(!isContainer(value)) {
                  containers = false;
                  problem = "an unexpected value follows the first JSON value";
                  break;
               }

               values.add(value);
            }
         }
         catch(IOException e) {
            problem = "invalid JSON follows the first JSON value: " + e.getMessage();
         }

         if(values.size() > 1 && containers) {
            if(problem != null) {
               warn("Only " + values.size() + " JSON values were read from the response; " +
                    problem);
            }

            return values;
         }

         if(problem != null || values.size() > 1) {
            warn("Only the first JSON value of the response was used; " +
                 (problem != null ? problem : "the other values are not all objects or arrays"));
         }

         return first;
      }
      catch(IOException e) {
         throw new InvalidJsonException(e);
      }
   }

   private static boolean isContainer(Object value) {
      return value instanceof Map || value instanceof List;
   }

   private static void warn(String message) {
      LOG.warn(message);
      CoreTool.addUserWarning(message);
   }

   @Override
   public String updateOutputString(String output, String path, Object value) {
      output = createParents(output, path);
      return parseContext.parse(output).set(path, value).jsonString();
   }

   /**
    * Reads the JSON document from the stream. A response made of several concatenated JSON
    * objects, such as the one InfluxDB returns for a chunked v1 query (one {"results":[...]}
    * object per series, one per line), is merged into a single document. The stream is only read
    * past its first value when that value is such a "results" object, so any other response is
    * parsed exactly as before.
    */
   @SuppressWarnings("unchecked")
   private Object readJson(JsonParser parser, Object first) {
      try {
         return doReadJson(parser, first);
      }
      catch(IOException e) {
         throw new InvalidJsonException(e);
      }
   }

   private Object doReadJson(JsonParser parser, Object first) throws IOException {
      final ObjectMapper mapper = ((JacksonJsonProvider) jsonProvider).getObjectMapper();
      final ObjectReader reader = mapper.readerFor(Object.class);

      final Map<String, Object> merged = (Map<String, Object>) first;

      while(parser.nextToken() != null) {
         final Object next = reader.readValue(parser);

         if(!isResultsObject(next)) {
            throw new IOException("Unexpected value in a chunked JSON response: expected an " +
                                  "object with a \"results\" array");
         }

         mergeResults((List<Object>) merged.get("results"),
                      (List<Object>) ((Map<String, Object>) next).get("results"));
      }

      return merged;
   }

   private static boolean isResultsObject(Object value) {
      return value instanceof Map && ((Map<?, ?>) value).get("results") instanceof List;
   }

   /**
    * Appends the series of each statement result of a later chunk to the statement result at the
    * same position in the first chunk. A statement that fails after its first chunk ends the
    * stream with a chunk holding only an {@code error}; that error is kept on the merged
    * statement, which stays flagged partial because it is not complete.
    */
   @SuppressWarnings("unchecked")
   private static void mergeResults(List<Object> target, List<Object> chunk) {
      for(int i = 0; i < chunk.size(); i++) {
         if(i >= target.size()) {
            target.add(chunk.get(i));
            continue;
         }

         final Object t = target.get(i);
         final Object c = chunk.get(i);

         if(!(t instanceof Map) || !(c instanceof Map)) {
            continue;
         }

         final Map<String, Object> tmap = (Map<String, Object>) t;
         final Object series = ((Map<String, Object>) c).get("series");

         if(series instanceof List) {
            Object existing = tmap.get("series");

            if(!(existing instanceof List)) {
               existing = new ArrayList<>();
               tmap.put("series", existing);
            }

            ((List<Object>) existing).addAll((List<Object>) series);
         }

         // Every chunk but the last of a statement is flagged "partial":true. The merged
         // statement is as complete as the chunk read last, so it takes that chunk's flag: a
         // stream that ends on a chunk still flagged partial was cut short and stays flagged.
         final Object error = ((Map<String, Object>) c).get("error");

         if(error != null && tmap.get("error") == null) {
            tmap.put("error", error);
         }

         if(Boolean.TRUE.equals(((Map<String, Object>) c).get("partial")) || error != null) {
            tmap.put("partial", Boolean.TRUE);
         }
         else {
            tmap.remove("partial");
         }
      }
   }

   /**
    * Removes, in place, every value the given JsonPath expressions select from the parsed
    * response. An expression that matches nothing, including one whose parent object is absent
    * from this response, is skipped rather than failing the others.
    *
    * @param json  a parsed response, as handed out by {@link #transform(InputStream)}.
    * @param paths the JsonPath expressions to remove.
    */
   public void deletePaths(Object json, List<String> paths) {
      if(json == null || paths == null || paths.isEmpty() ||
         !(jsonProvider.isMap(json) || jsonProvider.isArray(json)))
      {
         return;
      }

      final DocumentContext context = deleteContext.parse(json);

      for(String path : paths) {
         try {
            context.delete(path);
         }
         catch(PathNotFoundException ignore) {
            // Nothing to remove for this response.
         }
      }
   }

   private ParseContext createJsonPath() {
      final Configuration conf = Configuration.builder()
         .options(Option.DEFAULT_PATH_LEAF_TO_NULL)
         .jsonProvider(jsonProvider)
         .build();

      return JsonPath.using(conf);
   }

   private InputStream fixInput(InputStream input) {
      try {
         if("true".equals(SreeEnv.getProperty("debug.json"))) {
            File outfile = File.createTempFile("debug", ".json");
            FileOutputStream out = new FileOutputStream(outfile);
            CoreTool.copyTo(input, out);
            out.close();
            input = new FileInputStream(outfile);
            System.err.println("Json saved in: " + outfile);
         }

         input = ignoreInvalidInputPrefix(input);
         return fixJiveInput(input);
      }
      catch(IOException e) {
         throw new RuntimeException("Failed to check for invalid JSON", e);
      }
   }

   private InputStream ignoreInvalidInputPrefix(InputStream input) throws IOException {
      BufferedInputStream buffered = new BufferedInputStream(input, 100);
      buffered.mark(100);
      int readByte = buffered.read();
      long skipCount = 0;

      while(readByte > 128) {
         skipCount ++;
         readByte = buffered.read();
      }

      buffered.reset();
      buffered.skip(skipCount);

      return buffered;
   }

   private InputStream fixJiveInput(InputStream input) throws IOException {
      BufferedInputStream buffered = new BufferedInputStream(input, 100);

      buffered.mark(100);
      final boolean zip = isPrefix(buffered, new byte[] {0x50, 0x4b, 0x03, 0x04});
      buffered.reset();

      if(zip) {
         File outfile = File.createTempFile("json", ".zip");
         FileOutputStream out = new FileOutputStream(outfile);
         CoreTool.copyTo(buffered, out);
         out.close();
         ZipFile zfile = new ZipFile(outfile);
         ZipEntry entry = zfile.stream().findFirst().orElse(null);
         FileSystemService.getInstance().remove(outfile, 60000);

         if(entry != null) {
            return zfile.getInputStream(entry);
         }
      }

      byte[] jivePrefix = "throw 'allowIllegalResourceCall is false.';\n"
         .getBytes(StandardCharsets.UTF_8);
      boolean fixJive = isPrefix(buffered, jivePrefix);

      if(!fixJive) {
         buffered.reset();
      }

      return buffered;
   }

   private static boolean isPrefix(BufferedInputStream buffered, byte[] prefix) throws IOException {
      boolean found = true;

      for(int i = 0; i < prefix.length; i++) {
         int n = buffered.read();

         if(n != prefix[i] || n < 0) {
            found = false;
            break;
         }
      }

      return found;
   }

   private String createParents(String json, String path) {
      int parentLength = path.lastIndexOf('.');

      if(parentLength == -1) {
         return json;
      }

      String parentPath = path.substring(0, parentLength);

      try {
         if(parseContext.parse(json).read(parentPath) == null) {
            throw new PathNotFoundException();
         }
      }
      catch(PathNotFoundException e) {
         json = createParents(json, parentPath);
         json = parseContext.parse(json).set(parentPath, new LinkedHashMap()).jsonString();
      }

      return json;
   }

   private final ParseContext parseContext;

   private static final JsonProvider jsonProvider = new JacksonJsonProvider();
   private static final Logger LOG = LoggerFactory.getLogger(JsonTransformer.class);

   // SUPPRESS_EXCEPTIONS: a path through an object this response lacks must remove nothing, not throw
   private static final ParseContext deleteContext = JsonPath.using(
      Configuration.builder()
         .options(Option.SUPPRESS_EXCEPTIONS)
         .jsonProvider(jsonProvider)
         .build());
}
