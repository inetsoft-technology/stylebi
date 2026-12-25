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

package inetsoft.web.wiz.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * One callable endpoint as the wiz portal sees it.
 *
 * <p>{@code paged} is boxed rather than primitive because several connectors write it as the STRING
 * {@code "true"} and others omit it entirely; Jackson coerces the string, and the box lets "absent"
 * stay distinguishable from "false". As parsed it is only the JSON flag, which is not the
 * connector's pagination switch: {@code EndpointCatalogReader#readWithConnectorPaging} replaces it
 * with the connector's own {@code isPaged()} answer for the endpoint.</p>
 *
 * <p>Unknown properties are ignored on purpose, and the reverse of what the connector's own loader
 * requires. Fifteen connectors declare extra endpoint properties of their own — {@code pageType},
 * {@code pageLimit}, {@code pagePath}, {@code pageRequiredParameter}, {@code paginationPath},
 * {@code freePageLimit}, {@code url} — none of which this model needs. Binding strictly would take
 * those connectors' catalogues to zero. {@code post} and {@code bodyTemplate} are the exceptions
 * this model does carry, see below.</p>
 *
 * @param description what the endpoint is for. Null for the entries nobody has described yet, and
 *                    for the ones deliberately left blank because the vendor has withdrawn them.
 * @param post        whether the endpoint is called with POST. Boxed for the same reason as
 *                    {@code paged}: written as a boolean by some connectors, the string
 *                    {@code "true"} by others, and absent (GET) on most.
 * @param bodyTemplate the request body the connector fills in for a POST endpoint when the caller
 *                    supplies none (its dialog's template button). Null when the catalogue ships
 *                    none, in which case a POST endpoint needs a caller-supplied
 *                    {@code requestBody}.
 * @param responseSchema the response structure the connector's maintainer declared for this
 *                       endpoint, straight out of {@code endpoints.json}. Null means the endpoint
 *                       has not been curated, which is equivalent to not having declared one.
 *                       This record is the ONLY channel this value has into wiz.
 *
 *                       <p>Typed as {@code Object} rather than {@code Map<String, Object>} for the
 *                       same reason as {@code AbstractEndpoint.getResponseSchema}: the
 *                       representation allows an array at the root, and binding that to a
 *                       {@code Map} would be a type mismatch on a known property that
 *                       {@code ignoreUnknown} cannot excuse, which
 *                       {@link inetsoft.web.wiz.service.EndpointCatalogReader} would surface as an
 *                       {@code IOException} for the whole connector.</p>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record WizEndpointCatalogEntry(
   String name,
   String description,
   String suffix,
   Boolean paged,
   List<WizEndpointLookup> lookups,
   Object responseSchema,
   Boolean post,
   String bodyTemplate)
{
   /** @return a copy of this entry with {@code paged} replaced. */
   public WizEndpointCatalogEntry withPaged(Boolean paged) {
      return new WizEndpointCatalogEntry(
         name, description, suffix, paged, lookups, responseSchema, post, bodyTemplate);
   }
}
