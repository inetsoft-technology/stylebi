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
package inetsoft.test;

import inetsoft.util.ThreadContext;
import org.junit.jupiter.api.extension.*;

/**
 * Clears the thread principal before and after every test class. A class that sets a thread
 * principal and does not restore it would otherwise leak it into the later classes that the same
 * surefire fork runs, and code that branches on {@link ThreadContext#getPrincipal()} then behaves
 * differently depending on class order. core/pom.xml lists this class in
 * {@code junit.jupiter.extensions.autodetection.include} and it is registered in
 * META-INF/services, so it applies to every core test class.
 */
public final class ThreadPrincipalResetExtension implements BeforeAllCallback, AfterAllCallback {
   @Override
   public void beforeAll(ExtensionContext context) {
      ThreadContext.setPrincipal(null);
   }

   @Override
   public void afterAll(ExtensionContext context) {
      ThreadContext.setPrincipal(null);
   }
}
