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

package inetsoft.web.wiz.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.web.wiz.model.WizEndpointCatalog;
import inetsoft.web.wiz.model.WizEndpointCatalogEntry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads a connector's endpoint catalogue straight off its own classpath resource.
 *
 * <p>Deliberately not {@code EndpointJsonQuery.Endpoints.load}. That method binds each connector's
 * own {@code Endpoints} subclass, which core cannot reference, and it reads SreeEnv. More
 * importantly it converts a parse failure into an EMPTY map so the connector keeps starting — the
 * right trade for a query path, the wrong one for a catalogue read, where "empty" and "broken" must
 * stay distinguishable.</p>
 *
 * <p>The mapper is a plain one that ignores unknown properties, via the annotations on the model.
 * See {@code WizEndpointCatalogEntry} for why that is the opposite of the loader's requirement.</p>
 */
@Service
public class EndpointCatalogReader {
   /**
    * @param queryClass the connector's query class, which owns the resource.
    *
    * @return the catalogue, or null when this connector ships none — the same test
    *         {@code WizDatabaseController.classifyQueryClass} uses to answer ENDPOINT_CATALOG.
    *
    * @throws IOException when the resource exists but does not parse. A broken catalogue is
    *                     reported, never silently rendered as an empty one.
    */
   public WizEndpointCatalog read(Class<?> queryClass) throws IOException {
      try(InputStream input = queryClass.getResourceAsStream(RESOURCE)) {
         if(input == null) {
            return null;
         }

         WizEndpointCatalog catalog = MAPPER.readValue(input, WizEndpointCatalog.class);

         // A JSON document whose top-level value is the literal `null` parses without error to a
         // null catalogue, not to an exception. Left unchecked, the LOG.debug call below throws an
         // NPE on catalog.endpoints() -- which surfaces as a message-less NPE rather than the
         // IOException this method promises, and the caller cannot tell "document is null" from
         // "resource is missing" (the case that legitimately returns null, above).
         if(catalog == null) {
            throw new IOException(
               "endpoints.json for " + queryClass + " parsed to a JSON null document");
         }

         // An endpoints.json of "{}" is valid JSON with no endpoints array declared, which Jackson
         // binds to a null list rather than an empty one. Normalizing here -- not by giving
         // WizEndpointCatalog a compact constructor -- keeps the record an honest reflection of what
         // it parsed, and confines "missing array means empty" to this reader, which is a reading
         // policy rather than a fact about the document.
         if(catalog.endpoints() == null) {
            catalog = new WizEndpointCatalog(List.of());
         }

         LOG.debug("Read {} endpoint(s) for {}", catalog.endpoints().size(), queryClass);
         return catalog;
      }
   }

   /**
    * Reads the catalogue like {@link #read(Class)}, then replaces each entry's {@code paged} with
    * what the connector itself answers for that endpoint.
    *
    * <p>The JSON {@code paged} key is not the connector's pagination switch. Each connector's
    * {@code updatePagination} override decides how an endpoint pages: some read {@code paged},
    * others read a {@code pageType} (string, int or enum), and one pages every endpoint from its
    * constructor with no marker at all. The row-cap guard on add_table asks the live query
    * ({@code setEndpoint} then {@code isPaged()}); this asks the same question, so the catalogue
    * and the guard agree for every connector, including ones added later.</p>
    *
    * <p>The connector's answer is OR-ed with the JSON flag, so the catalogue can only gain
    * {@code true}. A query built here has no datasource and no parameters, so a connector whose
    * paging depends on either (it may throw, or answer "not paged" until a required parameter is
    * set) must not take a {@code paged:true} entry back to false. Any failure for an entry falls
    * back to the JSON flag for that entry alone.</p>
    *
    * <p>Not used by the summary count, which never reads {@code paged}.</p>
    *
    * @param queryClass the connector's query class, which owns the resource.
    *
    * @return the catalogue, or null when this connector ships none.
    *
    * @throws IOException when the resource exists but does not parse.
    */
   public WizEndpointCatalog readWithConnectorPaging(Class<?> queryClass) throws IOException {
      WizEndpointCatalog catalog = read(queryClass);

      if(catalog == null) {
         return null;
      }

      Method setEndpoint;
      Method isPaged;

      try {
         setEndpoint = queryClass.getMethod("setEndpoint", String.class);
         isPaged = queryClass.getMethod("isPaged");
      }
      catch(Throwable ex) {
         LOG.debug("{} does not answer isPaged per endpoint; keeping the catalogue's paged flags",
                   queryClass, ex);
         return catalog;
      }

      List<WizEndpointCatalogEntry> entries = new ArrayList<>(catalog.endpoints().size());

      for(WizEndpointCatalogEntry entry : catalog.endpoints()) {
         entries.add(withConnectorPaging(queryClass, setEndpoint, isPaged, entry));
      }

      return new WizEndpointCatalog(entries);
   }

   private WizEndpointCatalogEntry withConnectorPaging(Class<?> queryClass, Method setEndpoint,
                                                       Method isPaged,
                                                       WizEndpointCatalogEntry entry)
   {
      if(entry == null || entry.name() == null) {
         return entry;
      }

      boolean json = Boolean.TRUE.equals(entry.paged());

      try {
         // A fresh instance per entry: setEndpoint is a no-op when the name is unchanged, and a
         // connector that sets its paging in the constructor would otherwise carry state across.
         Object query = queryClass.getDeclaredConstructor().newInstance();
         setEndpoint.invoke(query, entry.name());
         boolean runtime = Boolean.TRUE.equals(isPaged.invoke(query));

         return entry.withPaged(runtime || json);
      }
      catch(Throwable ex) {
         LOG.debug("Could not ask {} whether endpoint '{}' pages; keeping paged={}",
                   queryClass, entry.name(), entry.paged(), ex);
         return entry;
      }
   }

   private static final String RESOURCE = "endpoints.json";
   private static final ObjectMapper MAPPER = new ObjectMapper();
   private static final Logger LOG = LoggerFactory.getLogger(EndpointCatalogReader.class);
}
