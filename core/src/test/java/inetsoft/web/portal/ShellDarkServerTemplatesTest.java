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
package inetsoft.web.portal;

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.support.AbstractMessageSource;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.mock.web.*;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.spring6.templateresolver.SpringResourceTemplateResolver;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;

import java.text.MessageFormat;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Renders the whole server page templates with the settings of WebConfig and checks the
 * {@code <html>} tag. In a light shell it must stay exactly as it was before shell dark.
 */
@Tag("core")
class ShellDarkServerTemplatesTest {
   private static final String ERROR = "error/error-template";
   private static final Pattern HTML_TAG = Pattern.compile("<html[^>]*>");

   private GenericApplicationContext applicationContext;
   private SpringTemplateEngine engine;

   @BeforeEach
   void setUp() {
      applicationContext = new GenericApplicationContext();
      applicationContext.refresh();

      SpringResourceTemplateResolver resolver = new SpringResourceTemplateResolver();
      resolver.setApplicationContext(applicationContext);
      resolver.setPrefix("classpath:/inetsoft/web/resources/");
      resolver.setSuffix(".html");
      resolver.setTemplateMode("LEGACYHTML5");
      resolver.setCacheable(false);

      engine = new SpringTemplateEngine();
      engine.setTemplateResolver(resolver);
      engine.setTemplateEngineMessageSource(new AbstractMessageSource() {
         @Override
         protected MessageFormat resolveCode(String code, Locale locale) {
            return new MessageFormat("message", locale);
         }
      });
   }

   @AfterEach
   void tearDown() {
      applicationContext.close();
   }

   // login is not changed here, it is the pattern the other pages copy
   @ParameterizedTest
   @ValueSource(strings = { "signup", "signupDetail", "restricted", ERROR, "login" })
   void lightTagIsUnchanged(String template) {
      String expected = ERROR.equals(template) ? "<html>" : "<html lang=\"en\">";

      assertEquals(expected, htmlTag(template, false, false));
      // a route that doesn't set the attribute renders light
      assertEquals(expected, htmlTag(template, null, false));
      assertEquals(expected, htmlTag(template, null, null));
   }

   @ParameterizedTest
   @ValueSource(strings = { "signup", "signupDetail", "restricted", ERROR, "login" })
   void darkTagHasTheShellClass(String template) {
      String expected = htmlTagWithClass(template, "shell-dark ");

      assertEquals(expected, htmlTag(template, true, false));
   }

   @ParameterizedTest
   @ValueSource(strings = { "signup", "signupDetail", "restricted", ERROR, "login" })
   void themeTagHasTheThemeClassOnly(String template) {
      String expected = htmlTagWithClass(template, "custom-theme");

      assertEquals(expected, htmlTag(template, false, true));
      assertEquals(expected, htmlTag(template, null, true));
   }

   private static String htmlTagWithClass(String template, String cssClass) {
      return (ERROR.equals(template) ? "<html" : "<html lang=\"en\"") +
         " class=\"" + cssClass + "\">";
   }

   /**
    * Renders a whole page and gets its opening tag.
    */
   private String htmlTag(String template, Boolean shellDark, Boolean customTheme) {
      Map<String, Object> model = new HashMap<>();
      model.put("linkUri", "http://localhost/");
      model.put("logoutUrl", "http://localhost/logout");
      model.put("customLogo", false);
      model.put("errorTitle", "Error");
      model.put("errorMsg", "A message");
      // the login page's own attributes
      model.put("selfSignUpEnabled", false);
      model.put("isNotTenantServer", true);
      model.put("enterpriseManagerLogin", false);
      model.put("loginAs", false);
      model.put("locales", List.of());
      model.put("currentUser", "");

      if(shellDark != null) {
         model.put("shellDark", shellDark);
      }

      if(customTheme != null) {
         model.put("customTheme", customTheme);
      }

      MockServletContext servletContext = new MockServletContext();
      WebContext context = new WebContext(
         JakartaServletWebApplication.buildApplication(servletContext).buildExchange(
            new MockHttpServletRequest(servletContext), new MockHttpServletResponse()),
         Locale.US, model);
      String html = engine.process(template, context);

      assertTrue(html.stripTrailing().endsWith("</html>"), template);
      Matcher tag = HTML_TAG.matcher(html);
      assertTrue(tag.find(), template);
      return tag.group();
   }
}
