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
package inetsoft.web.portal.controller;

import inetsoft.sree.SreeEnv;
import inetsoft.sree.portal.CustomThemesManager;
import inetsoft.sree.portal.PortalCustomCss;
import inetsoft.sree.security.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.util.MessageException;
import inetsoft.util.ThreadContext;
import inetsoft.util.Tool;
import inetsoft.web.assistant.AIAssistantController;
import inetsoft.web.portal.ShellDarkMode;
import inetsoft.web.viewsheet.service.LinkUri;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Controller;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.ModelAndView;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.*;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Stream;

@Controller
public class HomePageController {
   @Autowired
   public HomePageController(PortalCustomCss portalCustomCss, SecurityEngine securityEngine,
                             CustomThemesManager customThemesManager)
   {
      this.portalCustomCss = portalCustomCss;
      this.securityEngine = securityEngine;
      this.customThemesManager = customThemesManager;
      portalCustomCss.recordWebAssets();
   }

   @GetMapping({
      "/app", "/app/", "/app/index.html", "/app/adhoc", "/app/composer",
      "/app/portal", "/app/portal/**", "/app/viewer", "/app/viewer/**",
      "/app/wizard", "/app/wizard/**", "/app/reportviewer", "/app/reportviewer/**",
      "/app/embed/**"
   })
   public ModelAndView showHomePage(HttpServletRequest request, HttpServletResponse response,
                                    @LinkUri String linkUri)
   {
      return prepareHomePageResponse(request, response, linkUri);
   }

   private ModelAndView prepareHomePageResponse(HttpServletRequest request, HttpServletResponse response,
                                                @LinkUri String linkUri)
   {
      String header = CacheControl.noCache()
         .cachePrivate()
         .mustRevalidate()
         .getHeaderValue();
      response.setHeader(HttpHeaders.CACHE_CONTROL, header);

      String customLoadingText = SreeEnv.getProperty("portal.customLoadingText").replaceAll("\\s", " ");
      // the applied theme, or the theme of the thread's organization (when no principal is on the
      // thread, the OrganizationContextHolder's organization, else the default one)
      boolean customTheme = ShellDarkMode.isPortalThemed(
         customThemesManager, securityEngine.getSecurityProvider(),
         OrganizationManager.getInstance().getCurrentOrgID());
      Principal principal = request.getUserPrincipal() != null ?
         request.getUserPrincipal() : ThreadContext.getContextPrincipal();
      // read once, so the custom style sheets that keep the shell light are those the page links
      PortalCustomCss.Content customCss = portalCustomCss.getContent();
      // An embed page is shown inside a customer's own page, which the shell's dark mode must not
      // restyle (its loading splash, overflow and color-scheme would show dark there), so it
      // always renders light. It never shows the shell mode either, so it leaves the cookie that
      // remembers the user's choice for the login page and the workspace chooser alone.
      boolean embed = ShellDarkMode.isEmbedUrl(request.getRequestURI(), request.getContextPath());
      ShellDarkMode.Resolution resolution =
         embed ? null :
         ShellDarkMode.resolve(request, principal, customTheme, customCss.isPresent());
      boolean shellDark = resolution != null && resolution.dark();
      Cookie shellDarkCookie =
         resolution == null ? null : ShellDarkMode.getCookieUpdate(request, resolution);

      if(shellDarkCookie != null) {
         response.addCookie(shellDarkCookie);
      }

      ModelAndView model = new ModelAndView("app/index");
      model.addObject("linkUri", linkUri);
      model.addObject("customTheme", customTheme);
      model.addObject("shellDark", shellDark);
      // the modern look's body class, written with the page so the cool canvas is there from the
      // first paint instead of after /api/portal/get-portal-model (the client sets it again, from
      // the same property). An embed page sits in a customer's page and never takes the shell.
      model.addObject("vizShell", !embed &&
         SreeEnv.getBooleanProperty("viewsheet.modernVisualization", false, true));
      model.addObject("scriptThemeCssPath", shellDark ?
         ShellDarkMode.SCRIPT_THEME_CSS_PATH : customThemesManager.getScriptThemeCssPath(true));
      model.addObject("customLoadingText", customLoadingText);
      model.addObject("customLoadingLogo", SreeEnv.getProperty("portal.customLoadingLogo"));
      model.addObject("customCss", customCss.customCss());

      addAdditionalStyles(model, customCss, linkUri);
      addAdditionalScripts(model, customCss, linkUri);
      addOpenGraphTags(model, linkUri, request.getRequestURI(), request.getHeader("User-Agent"),
                       principal);

      return model;
   }


   @PostMapping({"/app/portal/**", "/app/viewer/**", "/app/reportviewer/**"})
   public ModelAndView postHomePage(HttpServletRequest request, HttpServletResponse response,
                                    @LinkUri String linkUri)
   {
      final ModelAndView model = prepareHomePageResponse(request, response, linkUri);
      final Map<String, String[]> parameterMap = new HashMap<>(request.getParameterMap());
      final Map<String, String[]> queryParams = Tool.parseQueryString(request.getQueryString());

      // subtract query params to leave only post params.
      for(Map.Entry<String, String[]> entry : queryParams.entrySet()) {
         if(Arrays.equals(entry.getValue(), parameterMap.get(entry.getKey()))) {
            parameterMap.remove(entry.getKey());
         }
      }

      model.addObject("postParams", parameterMap);
      return model;
   }

   private void addOpenGraphTags(ModelAndView model, String linkUri, String requestUri,
                                 String userAgent, Principal principal)
   {
      String title = null;
      String description = null;
      String url = null;

      if(isBotAgent(userAgent)) {
         // only open the viewsheet/report for bot agents that use the Open Graph tags as this can
         // be a little time-consuming
         try {
            int index = requestUri.indexOf("/app/viewer/view/");

            if(index >= 0) {
               String path = requestUri.substring(index + 17);
               url = linkUri + "app/viewer/view/" + path;
               String assetId;

               if(path.startsWith("global/")) {
                  String assetPath = path.substring(7);
                  assetId = "1^128^__NULL__^" + URLDecoder.decode(assetPath, StandardCharsets.UTF_8);
               }
               else if(path.startsWith("user/")) {
                  path = path.substring(5);
                  index = path.indexOf('/');
                  String user = path.substring(0, index);
                  String assetPath = path.substring(index + 1);
                  assetId = "4^128^" + user + "^" + URLDecoder.decode(assetPath, StandardCharsets.UTF_8);
               }
               else {
                  assetId = URLDecoder.decode(path, StandardCharsets.UTF_8);
               }

               AssetRepository repository = AssetUtil.getAssetRepository(false);
               AssetEntry entry = AssetEntry.createAssetEntry(assetId);

               // Bug #77261: the identifier keeps its own orgID, so the sheet must be opened
               // with a READ check against the requesting user (a null user skips the check).
               // Nothing derived from the sheet is disclosed without a principal or on denial.
               if(principal == null) {
                  entry = null;
               }

               if(entry != null) {
                  entry = repository.getAssetEntry(entry);
               }

               Viewsheet vs = null;

               if(entry != null) {
                  try {
                     vs = (Viewsheet) repository.getSheet(entry, principal, true, AssetContent.ALL);
                  }
                  catch(MessageException e) {
                     LOG.debug("Viewsheet is not readable for Open Graph tags: {}", requestUri, e);
                  }
               }

               if(vs != null) {
                  title = entry.getAlias() == null ? entry.getPath() : entry.getAlias();
                  description = vs.getViewsheetInfo().getDescription();

                  index = title.lastIndexOf('/');

                  if(index >= 0) {
                     title = title.substring(index + 1);
                  }
               }
            }
         }
         catch(Exception e) {
            LOG.error("Failed to get title and description for URL: {}", requestUri, e);
         }
      }

      if(title == null) {
         title = SreeEnv.getProperty("share.opengraph.title");
      }

      if(description == null) {
         description = SreeEnv.getProperty("share.opengraph.description");
      }

      if(url == null) {
         url = linkUri + "/app/portal";
      }

      OpenGraphImage image = getOpenGraphImage(linkUri);

      // Normalize the strings, these are used as attribute values, so the whitespace that we allow
      // is a space (ASCII 32) character.
      String siteName = SreeEnv.getProperty("share.opengraph.sitename").replaceAll("\\s", " ");
      title = title.replaceAll("\\s", " ");
      description = description.replaceAll("\\s", " ");

      model.addObject("openGraphSiteName", siteName);
      model.addObject("openGraphTitle", title);
      model.addObject("openGraphDescription", description);
      model.addObject("openGraphUrl", url);
      model.addObject("openGraphImage", image.url);
      model.addObject("openGraphImageWidth", image.width);
      model.addObject("openGraphImageHeight", image.height);
   }

   private void addAdditionalStyles(ModelAndView model, PortalCustomCss.Content content,
                                    String linkUri)
   {
      addAdditionalTags(model, "additionalStyles", content.styles(), content.webAssets().stream()
         .filter(PortalCustomCss::isStyleSheet), linkUri);
   }

   private void addAdditionalScripts(ModelAndView model, PortalCustomCss.Content content,
                                     String linkUri)
   {
      List<String> scripts =
         PortalCustomCss.getEntries(SreeEnv.getProperty("portal.additional.scripts"));
      addAdditionalTags(model, "additionalScripts", scripts, content.webAssets().stream()
         .filter(file -> file.toLowerCase().endsWith(".js")), linkUri);
   }

   // the property's links, then the files of the web-assets folder
   private void addAdditionalTags(ModelAndView model, String key, List<String> links,
                                  Stream<String> webAssets, String linkUri)
   {
      List<String> tags = new ArrayList<>();
      links.forEach(link -> tags.add(resolveTagLink(link, linkUri)));
      webAssets.forEach(file -> tags.add(linkUri + file));
      model.addObject(key, tags);
   }

   private String resolveTagLink(String href, String base) {
      try {
         URI uri = new URI(href);

         if(!uri.isAbsolute()) {
            return base + href;
         }
      }
      catch(URISyntaxException e) {
         LOG.debug("Invalid additional URL: {}", href, e);
      }

      return href;
   }

   private boolean isBotAgent(String userAgent) {
      if(userAgent == null) {
         return false;
      }

      String lower = userAgent.toLowerCase();

      for(String botAgent : botAgents) {
         if(lower.contains(botAgent)) {
            return true;
         }
      }

      return false;
   }

   private OpenGraphImage getOpenGraphImage(String linkUri) {
      String image = SreeEnv.getProperty("share.opengraph.image");
      URL resource = null;

      if(!StringUtils.hasText(image)) {
         image = "/images/logo.png";
      }

      if(image.startsWith("http")) {
         try {
            resource = URI.create(image).toURL();
         }
         catch(MalformedURLException e) {
            LOG.warn("Invalid image URL: {}", image, e);
         }
      }
      else if(image.startsWith("//")) {
         if(linkUri.startsWith("http")) {
            int index = linkUri.indexOf(':');

            if(index > 0) {
               try {
                  resource = URI.create(linkUri.substring(0, index + 1) + image).toURL();
               }
               catch(MalformedURLException e) {
                  throw new RuntimeException(e);
               }
            }
         }
      }
      else {
         if(image.startsWith("/")) {
            image = image.substring(1);
         }

         resource = getClass().getResource("/inetsoft/web/resources/" + image);
         image = linkUri + image;
      }

      imageLock.lock();

      try {
         if(cachedImage == null || !cachedImage.url.equals(image)) {
            int width = -1;
            int height = -1;

            if(resource != null) {
               try {
                  BufferedImage img = ImageIO.read(resource);
                  width = img.getWidth();
                  height = img.getHeight();
               }
               catch(Exception e) {
                  LOG.warn("Failed to resolve image URL: {}", resource, e);
               }
            }

            cachedImage =  new OpenGraphImage(image, width, height);
         }

         return cachedImage;
      }
      finally {
         imageLock.unlock();
      }
   }


   private final PortalCustomCss portalCustomCss;
   private final SecurityEngine securityEngine;
   private final CustomThemesManager customThemesManager;
   private final Lock imageLock = new ReentrantLock();
   private volatile OpenGraphImage cachedImage;
   private static final Set<String> botAgents =
      new HashSet<>(Arrays.asList("facebook", "slackbot", "linkedinbot", "twitterbot"));
   private static final Logger LOG = LoggerFactory.getLogger(HomePageController.class);

   private static final class OpenGraphImage {
      public OpenGraphImage(String url, int width, int height) {
         this.url = url;
         this.width = width;
         this.height = height;
      }

      private final String url;
      private final int width;
      private final int height;
   }
}
