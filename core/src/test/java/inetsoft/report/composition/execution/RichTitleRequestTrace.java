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
package inetsoft.report.composition.execution;

import inetsoft.uql.viewsheet.*;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

/**
 * Records what a request of a dashboard runs for one assembly, in order: the letter of each
 * expression made by {@link #step}, U for an update of the assembly and F for a fetch of its data.
 */
public final class RichTitleRequestTrace {
   /**
    * Adds the input that holds the letters to the sheet.
    */
   public RichTitleRequestTrace(Viewsheet vs) {
      input = new TextInputVSAssembly(vs, NAME);
      vs.addAssembly(input);
   }

   /**
    * @return an expression that leaves its letter in the trace.
    */
   public static String step(String letter, String value) {
      return "=" + script(letter) + value;
   }

   /**
    * @return a statement that leaves its letter in the trace.
    */
   public static String script(String letter) {
      return NAME + ".value = " + NAME + ".value + '" + letter + "'; ";
   }

   /**
    * @return the letters of what the request ran for the assembly on this thread, or none.
    */
   public String of(String name, Request request) throws Exception {
      input.setSelectedObject(".");

      try(MockedStatic<VSAQuery> ignored = Mockito.mockStatic(VSAQuery.class, call -> {
         if("createVSAQuery".equals(call.getMethod().getName()) &&
            call.getArgument(1) instanceof VSAssembly assembly && name.equals(assembly.getName()))
         {
            String caller = StackWalker.getInstance().walk(frames -> frames
               .filter(f -> f.getClassName().equals(ViewsheetSandbox.class.getName()))
               .findFirst().map(StackWalker.StackFrame::getMethodName).orElse(""));

            if("doExecuteData".equals(caller)) {
               input.setSelectedObject(input.getSelectedObject() + "F");
            }
            else if("refreshMetaData".equals(caller)) {
               input.setSelectedObject(input.getSelectedObject() + "U");
            }
         }

         return call.callRealMethod();
      })) {
         request.run();
      }

      String letters = input.getSelectedObject().toString().substring(1);
      return letters.isEmpty() ? "none" : letters;
   }

   public interface Request {
      void run() throws Exception;
   }

   private final TextInputVSAssembly input;
   private static final String NAME = "trace";
}
