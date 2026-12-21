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
package inetsoft.uql.asset;

import inetsoft.util.LogException;
import inetsoft.util.log.LogLevel;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Invalid dependency exception.
 *
 * @version 8.0
 * @author InetSoft Technology Corp
 */
public class InvalidDependencyException extends Exception
   implements LogException, Serializable
{
   /**
    * Constructor.
    */
   public InvalidDependencyException() {
      super();
   }

   /**
    * Constructor.
    */
   public InvalidDependencyException(String message) {
      super(message);
   }

   /**
    * Constructor.
    */
   public InvalidDependencyException(String message, Throwable cause) {
      super(message);
      this.cause = cause;
   }

   /**
    * Constructor.
    */
   public InvalidDependencyException(Throwable cause) {
      super(cause.getMessage());
      this.cause = cause;
   }

   /**
    * Constructor.
    *
    * @param message the message shown to the user, unchanged by the cycle.
    * @param cycle   the names of the assemblies that form the dependency cycle, first and last
    *                being the same assembly, or empty when the path is not known.
    */
   public InvalidDependencyException(String message, List<String> cycle) {
      super(message);
      this.cycle = cycle == null ? new ArrayList<>() : new ArrayList<>(cycle);
   }

   /**
    * Get the names of the assemblies that form the dependency cycle. The message itself does not
    * carry them because the Composer shows it as is.
    *
    * @return the cycle path, first and last being the same assembly, or an empty list when the
    *         path is not known.
    */
   public List<String> getCycle() {
      return cycle == null ? Collections.emptyList() : Collections.unmodifiableList(cycle);
   }

   /**
    * Set the exception log level.
    * @param level the specified log level.
    */
   public void setLogLevel(LogLevel level) {
      this.level = level;
   }

   /**
    * Get the log level of the exception.
    * @return the log level.
    */
   @Override
   public LogLevel getLogLevel() {
      return level;
   }

   /**
    * Get wrapped throwable if any.
    */
   public Throwable getThrowable() {
      return cause;
   }
   
   private Throwable cause = null;
   private ArrayList<String> cycle = null;
   private LogLevel level = LogLevel.INFO;
}
