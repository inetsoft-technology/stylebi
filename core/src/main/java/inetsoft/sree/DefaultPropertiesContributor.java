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
package inetsoft.sree;

import java.util.List;

/**
 * Adds built-in default properties to the ones in {@code /inetsoft/report/defaults.properties}.
 * A module that ships default values for its own properties registers an implementation as a
 * {@link java.util.ServiceLoader} service
 * ({@code META-INF/services/inetsoft.sree.DefaultPropertiesContributor}).
 * <p>
 * The added properties form part of the built-in defaults: they are returned by
 * {@link SreeEnv#getDefaultProperties()}, used when a property is not set anywhere else, and used
 * to map {@code INETSOFT_*} environment variables to property names. A property that
 * {@code defaults.properties} already defines keeps its value there.
 */
public interface DefaultPropertiesContributor {
   /**
    * Gets the class path resources, in properties file format, that hold the default values.
    * Each one is resolved like {@link Class#getResourceAsStream(String)} of the contributor
    * class, so a name that starts with {@code /} is an absolute path.
    *
    * @return the resource paths, e.g. {@code /com/example/defaults.properties}.
    */
   List<String> getResourceNames();
}
