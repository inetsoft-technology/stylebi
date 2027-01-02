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
package inetsoft.uql.viewsheet;

import inetsoft.sree.security.IdentityID;
import inetsoft.uql.viewsheet.internal.AnnotationVSUtil;
import inetsoft.uql.viewsheet.internal.TextInputVSAssemblyInfo;
import inetsoft.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Viewsheet bookmark, stores the bookmarks of a viewsheet per user.
 *
 * @version 8.5
 * @author InetSoft Technology Corp
 */
public class VSBookmark implements XMLSerializable {
   /**
    * The home bookmark.
    */
   public static final String HOME_BOOKMARK = "(Home)";
   /**
    * The default state when opening a viewsheet.
    */
   public static final String INITIAL_STATE = "(Initial)";

   /**
    * Create a viewsheet bookmark.
    */
   public VSBookmark() {
      super();

      this.bmap = new HashMap<>();
      this.bookmarksInfo = new HashMap<>();
   }

   /**
    * Create a viewsheet bookmark.
    * @param identifier the specified identifier.
    * @param user the specified user.
    */
   public VSBookmark(String identifier, IdentityID user) {
      this();

      this.identifier = identifier;
      this.user = user;
   }

   /**
    * Get the viewsheet identifier.
    * @return the viewsheet identifier.
    */
   public String getIdentifier() {
      return identifier;
   }

   /**
    * Set the viewsheet identifier.
    * @param identifier the specified viewsheet identifier.
    */
   public void setIdentifier(String identifier) {
      this.identifier = identifier;
   }

   /**
    * Get the user of this viewsheet bookmark.
    * @return the user of this viewsheet bookmark.
    */
   public IdentityID getUser() {
      return user;
   }

   /**
    * Set the user.
    * @param user the specified user.
    */
   public void setUser(IdentityID user) {
      this.user = user;

      for(VSBookmarkInfo info : bookmarksInfo.values()) {
         info.setOwner(user);
      }
   }

   @Override
   public boolean equals(Object o) {
      if(this == o) {
         return true;
      }

      if(o == null || getClass() != o.getClass()) {
         return false;
      }

      VSBookmark that = (VSBookmark) o;
      return Objects.equals(identifier, that.identifier) &&
         Objects.equals(user, that.user) &&
         Objects.equals(bookmark, that.bookmark);
   }

   @Override
   public int hashCode() {
      return Objects.hash(identifier, user, bookmark);
   }

   /**
    * Check if contains a bookmark.
    * @param name the name of the specified bookmark.
    * @return <tt>true</tt> if contains it, <tt>false</tt> otherwise.
    */
   public boolean containsBookmark(String name) {
      return bmap.containsKey(name);
   }

   /**
    * Get user defined default bookmark.
    * @return user defined default bookmark if any.
    */
   public DefaultBookmark getDefaultBookmark() {
      return bookmark;
   }

   /**
    * Set user defined default bookmark.
    * @param bookmark the specified user defined bookmark.
    */
   public void setDefaultBookmark(DefaultBookmark bookmark) {
      this.bookmark = bookmark;
   }

   /**
    * Merges bookmarks from {@code imported} into this instance.
    * For each bookmark name in {@code imported}, the imported entry overwrites any
    * existing entry with the same name. Bookmark names present only in this instance
    * are preserved unchanged. The {@link DefaultBookmark} preference is kept from this
    * instance if already set; otherwise the imported value is used.
    *
    * @param imported the source bookmark set to merge from. The caller must not use
    *                 {@code imported} after this call if it may be mutated, because
    *                 the merged {@link VSBookmarkInfo} objects are shared by reference.
    */
   public void mergeFrom(VSBookmark imported) {
      Objects.requireNonNull(imported, "imported must not be null");
      bmap.putAll(imported.bmap);
      bookmarksInfo.putAll(imported.bookmarksInfo);

      if(bookmark == null && imported.bookmark != null) {
         bookmark = imported.bookmark;
      }
   }

   /**
    * Checks whether the stored bookmark state is structurally compatible with {@code vs}.
    * Compares the {@code <assembly>} elements in the stored state XML against the current
    * viewsheet's assemblies. Returns an empty result for {@link #HOME_BOOKMARK} and
    * {@link #INITIAL_STATE}: Home is only read for annotations (not full state), so missing
    * assemblies do not affect it; INITIAL_STATE is a runtime-only mirror of Home.
    *
    * @param bookmarkName the name of the bookmark to check.
    * @param vs           the current viewsheet to compare against.
    * @return a {@link BookmarkIncompatibility} describing any structural drift found.
    */
   public BookmarkIncompatibility getIncompatibilities(String bookmarkName, Viewsheet vs) {
      Objects.requireNonNull(vs, "vs must not be null");

      if(HOME_BOOKMARK.equals(bookmarkName) || INITIAL_STATE.equals(bookmarkName)) {
         return new BookmarkIncompatibility(
            new ArrayList<>(), new ArrayList<>(), false);
      }

      byte[] bytes = (byte[]) bmap.get(bookmarkName);

      if(bytes == null) {
         return new BookmarkIncompatibility(
            new ArrayList<>(), new ArrayList<>(), false);
      }

      List<String> missingAssemblies = new ArrayList<>();
      List<String> typeChanges = new ArrayList<>();

      try {
         Document doc = Tool.parseXML(new ByteArrayInputStream(bytes));
         Element root = doc.getDocumentElement();
         // Note: this searches only direct-child <assembly> elements (one level deep).
         // Assemblies inside embedded sub-viewsheets are not checked. This is a known
         // limitation: embedded viewsheet incompatibilities are not detected.
         NodeList anodes = Tool.getChildNodesByTagName(root, "assembly");

         for(int i = 0; i < anodes.getLength(); i++) {
            Element anode = (Element) anodes.item(i);
            Element nnode = Tool.getChildNodeByTagName(anode, "name");
            String name = Tool.getValue(nnode);

            if(name == null || name.isEmpty()) {
               continue;
            }

            VSAssembly assembly = vs.getAssembly(name);

            if(assembly == null) {
               missingAssemblies.add(name);
            }
            else {
               String savedClass = Tool.getAttribute(anode, "class");

               if(savedClass == null) {
                  LOG.warn("Bookmark '{}': assembly '{}' has no class attribute in stored state",
                     bookmarkName, name);
               }
               else if(!savedClass.equals(assembly.getClass().getName())) {
                  typeChanges.add(name);
               }
            }
         }
      }
      catch(Exception ex) {
         LOG.warn("Failed to check bookmark compatibility for '{}'", bookmarkName, ex);
         return new BookmarkIncompatibility(
            new ArrayList<>(), new ArrayList<>(), true);
      }

      return new BookmarkIncompatibility(missingAssemblies, typeChanges, false);
   }

   /**
    * Get the bookmark.
    * @param name the specified bookmark name.
    * @param vs the specifie viewsheet.
    * @return the viewsheet applied this bookmark.
    */
   public Viewsheet getBookmark(String name, Viewsheet vs) {
      byte[] bytes = (byte[]) bmap.get(name);

      if(bytes == null) {
         return vs;
      }

      try {
         ByteArrayInputStream in = new ByteArrayInputStream(bytes);
         Document doc = Tool.parseXML(in);
         Element elem = doc.getDocumentElement();

         if(HOME_BOOKMARK.equals(name)) {
            AnnotationVSUtil.parseAllAnnotations(elem, vs);
         }
         else {
            vs.parseState(elem, true);
         }
      }
      catch(Exception ex) {
         // should not happen
         LOG.error("Failed to parse bookmark", ex);
      }

      return vs;
   }

   /**
    * Get specified bookmarks content.
    */
   public Object getBookmarkData(String name) {
      return bmap.get(name);
   }

   /**
    * Set specified bookmarks content.
    */
   public void setBookmarkData(String name, Object data) {
      bmap.put(name, data);
   }

   /**
    * Blank the selected value of every password text input in the state bytes of a bookmark,
    * the same way a Snapshot export leaves it out of the viewsheet itself.
    * <p>
    * The state of an assembly inside an embedded viewsheet is written under the embedded
    * viewsheet's own element and carries only its local name, so the absolute name used to
    * look the assembly up is rebuilt from the enclosing embedded viewsheet names. Only the
    * selected value span of a password input is rewritten; every other byte is kept.
    * <p>
    * Fails closed: if the assembly nesting of the state cannot be followed, the selected value
    * of every text input in it is blanked rather than returning the original bytes.
    */
   static byte[] removePasswordState(byte[] bytes, Viewsheet vs) {
      if(bytes == null) {
         return null;
      }

      String xml = new String(bytes, StandardCharsets.UTF_8);
      String blank = "<state_selectedObject><![CDATA[" + Tool.getDataString(null) +
         "]]></state_selectedObject>";
      String textInputClass = TextInputVSAssembly.class.getName();
      String viewsheetClass = Viewsheet.class.getName();
      Matcher matcher = ASSEMBLY_TOKEN.matcher(xml);
      List<AssemblyFrame> stack = new ArrayList<>();
      StringBuilder buf = new StringBuilder();
      int copied = 0;
      boolean changed = false;
      boolean balanced = true;

      while(matcher.find()) {
         String token = matcher.group();

         if(token.startsWith("<![CDATA[")) {
            continue;
         }

         if(!token.startsWith("</")) {
            AssemblyFrame frame = new AssemblyFrame();
            Matcher cmatcher = CLASS_ATTR.matcher(token);
            frame.cls = cmatcher.find() ? cmatcher.group(1) : null;
            frame.bodyStart = matcher.end();

            if(xml.startsWith(NAME_OPEN, frame.bodyStart)) {
               int nend = xml.indexOf(NAME_CLOSE, frame.bodyStart + NAME_OPEN.length());

               if(nend > 0) {
                  frame.name = xml.substring(frame.bodyStart + NAME_OPEN.length(), nend);
                  frame.bodyStart = nend + NAME_CLOSE.length();
               }
            }

            stack.add(frame);
            continue;
         }

         if(stack.isEmpty()) {
            balanced = false;
            break;
         }

         AssemblyFrame frame = stack.remove(stack.size() - 1);

         if(!textInputClass.equals(frame.cls) || frame.name == null) {
            continue;
         }

         StringBuilder absName = new StringBuilder();

         for(AssemblyFrame parent : stack) {
            if(viewsheetClass.equals(parent.cls) && parent.name != null) {
               absName.append(parent.name).append('.');
            }
         }

         absName.append(frame.name);
         VSAssembly assembly = vs.getAssembly(absName.toString());

         if(assembly instanceof TextInputVSAssembly &&
            ((TextInputVSAssemblyInfo) assembly.getVSAssemblyInfo()).isPassword())
         {
            String body = xml.substring(frame.bodyStart, matcher.start());
            buf.append(xml, copied, frame.bodyStart);
            buf.append(SELECTED_OBJECT_STATE.matcher(body).replaceAll(
               Matcher.quoteReplacement(blank)));
            copied = matcher.start();
            changed = true;
         }
      }

      if(!balanced || !stack.isEmpty()) {
         return blankAllTextInputState(xml, blank).getBytes(StandardCharsets.UTF_8);
      }

      if(!changed) {
         return bytes;
      }

      buf.append(xml, copied, xml.length());
      return buf.toString().getBytes(StandardCharsets.UTF_8);
   }

   private static String blankAllTextInputState(String xml, String blank) {
      Matcher matcher = TEXT_INPUT_STATE.matcher(xml);
      StringBuilder buf = new StringBuilder();

      while(matcher.find()) {
         String body = SELECTED_OBJECT_STATE.matcher(matcher.group(3)).replaceAll(
            Matcher.quoteReplacement(blank));
         matcher.appendReplacement(
            buf, Matcher.quoteReplacement(matcher.group(1) + body + "</assembly>"));
      }

      matcher.appendTail(buf);
      return buf.toString();
   }

   private static final class AssemblyFrame {
      private String cls;
      private String name;
      private int bodyStart;
   }

   /**
    * Add the default bookmark.
    * @param vs the specified viewsheet.
    */
   public void addHomeBookmark(Viewsheet vs, boolean runtime) {
      addBookmark(HOME_BOOKMARK, vs, VSBookmarkInfo.ALLSHARE, false, runtime);
   }

   /**
    * Get the home bookmark.
    * @param vs the specified viewsheet.
    * @return the viewsheet applied the home bookmark.
    */
   public Viewsheet getHomeBookmark(Viewsheet vs) {
      return getBookmark(HOME_BOOKMARK, vs);
   }

   /**
    * Add current state as a bookmark.
    * @param name the specified bookmark name.
    * @param vs the specified viewsheet.
    */
   public void addBookmark(String name, Viewsheet vs, int type,
      boolean readOnly, boolean runtime)
   {
      try {
         ByteArrayOutputStream out = new ByteArrayOutputStream();
         PrintWriter writer = new PrintWriter(new OutputStreamWriter(out, StandardCharsets.UTF_8));
         vs.writeState(writer, runtime);
         writer.close();
         bmap.put(name, out.toByteArray());
         long ctime = System.currentTimeMillis();
         VSBookmarkInfo info = bookmarksInfo.get(name);

         if(info == null) {
            bookmarksInfo.put(name, new VSBookmarkInfo(name, type, user, readOnly, ctime, ctime, ctime));
         }
         else {
            bookmarksInfo.put(name, new VSBookmarkInfo(name, type, user, readOnly, ctime,
                                                       info.getLastAccessed(), info.getCreateTime()));
         }
      }
      catch(Exception ex) {
         // should not happen
         LOG.error("Failed to write bookmark", ex);
      }
   }

   /**
    * Removes the bookmark with the given name from both the data map and the info map.
    * Does nothing if the name does not exist.
    *
    * @param name the bookmark name to remove.
    */
   public void removeBookmark(String name) {
      bmap.remove(name);
      bookmarksInfo.remove(name);
   }

   /**
    * Rename a bookmark.
    * @param nname the specified new bookmark name.
    * @param oname the specified old bookmark name.
    */
   public void editBookmark(String nname, String oname, int type,
      boolean readOnly)
   {
      if(!oname.equals(HOME_BOOKMARK) && !nname.equals(HOME_BOOKMARK)) {
         Object data = bmap.get(oname);

         if(data == null) {
            throw new RuntimeException("Bookmark doesn't exist: " + oname);
         }

         data = bmap.remove(oname);
         bmap.put(nname, data);

         VSBookmarkInfo info = bookmarksInfo.get(oname);
         info.setName(nname);
         info.setType(type);
         info.setReadOnly(readOnly);
         long ctime = new Date().getTime();
         info.setLastModified(ctime);
         bookmarksInfo.remove(oname);
         bookmarksInfo.put(nname, info);
      }
   }

   /**
    * Clear all bookmarks.
    */
   public void clearBookmarks() {
      bmap.clear();
      bookmarksInfo.clear();
   }

   /**
    * Get all bookmark names.
    * @return all bookmark names.
    */
   public String[] getBookmarks() {
      return bmap.keySet().stream()
         .sorted()
         .toArray(String[]::new);
   }

   /**
    * Write the xml segment to print writer.
    * @param writer the destination print writer.
    */
   @Override
   public void writeXML(PrintWriter writer) {
      writeXML(writer, null);
   }

   /**
    * Write the xml segment to print writer.
    * @param writer the destination print writer.
    * @param snapshotVs the viewsheet of a Snapshot export, or null for an ordinary write. A
    *                   bookmark holds the state bytes written when it was saved, so for a
    *                   snapshot the value of every password text input is dropped from them.
    */
   public void writeXML(PrintWriter writer, Viewsheet snapshotVs) {
      writer.print("<bookmarks class=\"" + getClass().getName() + "\"");

      if(bookmark != null) {
         writer.print(" defaultBookmark=\"");
         writer.print(Tool.escape(bookmark.getName()));
         writer.print("\"");

         String defOwner = Tool.escape(bookmark.getOwner().convertToKey());

         if(!"".equals(defOwner)) {
            writer.print(" defaultBookmarkUser=\"");
            writer.print(defOwner);
            writer.print("\"");
         }
      }

      writer.println(">");
      writer.println("<Version>" + FileVersions.ASSET + "</Version>");

      for(Map.Entry<String, Object> e : bmap.entrySet()) {
         String key = e.getKey();
         byte[] bytes = (byte[]) e.getValue();

         if(snapshotVs != null) {
            bytes = removePasswordState(bytes, snapshotVs);
         }

         String val = Encoder.encodeAsciiHex(bytes);

         writer.println("<bookmark>");
         writer.print("<name" + Tool.cdataDataAttr(key) + ">");
         writer.print("<![CDATA[" + Tool.cdataData(key) + "]]>");
         writer.println("</name>");
         writer.print("<value>");
         writer.print("<![CDATA[" + val + "]]>");
         writer.println("</value>");

         VSBookmarkInfo info = bookmarksInfo.get(key);

         writer.print("<type>");
         writer.print("<![CDATA[" + info.getType() + "]]>");
         writer.println("</type>");
         writer.print("<readOnly>");
         writer.print("<![CDATA[" + info.isReadOnly() + "]]>");
         writer.println("</readOnly>");
         writer.print("<lastModifyTime>");
         writer.print("<![CDATA[" + info.getLastModified() + "]]>");
         writer.println("</lastModifyTime>");
         writer.print("<lastAccessedTime>");
         writer.print("<![CDATA[" + info.getLastAccessed() + "]]>");
         writer.println("</lastAccessedTime>");
         writer.print("<createTime>");
         writer.print("<![CDATA[" + info.getCreateTime() + "]]>");
         writer.println("</createTime>");
         writer.println("</bookmark>");
      }

      writer.println("</bookmarks>");
   }

   /**
    * Method to parse an xml segment.
    * @param elem the specified xml element.
    */
   @Override
   public void parseXML(Element elem) throws Exception {
      if(Tool.getAttribute(elem, "defaultBookmark") != null) {
         String name = Tool.getAttribute(elem, "defaultBookmark");
         IdentityID owner = IdentityID.getIdentityIDFromKey(Tool.getAttribute(elem, "defaultBookmarkUser"));
         bookmark = new DefaultBookmark(name, owner);
      }

      NodeList bnodes = Tool.getChildNodesByTagName(elem, "bookmark");

      for(int i = 0; i < bnodes.getLength(); i++) {
         Element bnode = (Element) bnodes.item(i);
         Element nnode = Tool.getChildNodeByTagName(bnode, "name");
         Element vnode = Tool.getChildNodeByTagName(bnode, "value");
         Element typeNode = Tool.getChildNodeByTagName(bnode, "type");
         Element rwNode = Tool.getChildNodeByTagName(bnode, "readOnly");
         Element modifyTimeNode =
            Tool.getChildNodeByTagName(bnode, "lastModifyTime");
         Element accessTimeNode =
                 Tool.getChildNodeByTagName(bnode, "lastAccessedTime");
         Element createTimeNode =
                 Tool.getChildNodeByTagName(bnode, "createTime");

         String name = Tool.getCDATAData(nnode);

         // for BC, remove the old initalize bookmark status
         if("__DEFAULT_BOOKMARK__".equals(name)) {
            continue;
         }

         String val = Tool.getValue(vnode);

         // Fix backwards compatibility issue, in previous versions
         // (before 11.4) all Bookmarks were "private" and did not contain
         // a "type" attribute. Note: this is reverting change from bug
         // bug1353395468311

         int type = typeNode == null ? VSBookmarkInfo.PRIVATE :
            Integer.parseInt(Tool.getValue(typeNode));
         boolean readOnly = rwNode == null || Tool.equals("true", Tool.getValue(rwNode));

         long lastModifyTime = modifyTimeNode == null ? System.currentTimeMillis() :
                 Long.parseLong(Tool.getValue(modifyTimeNode));
         long lastAccessTime = lastModifyTime;

         if(accessTimeNode != null && Long.parseLong(Tool.getValue(accessTimeNode)) > 0) {
            lastAccessTime = Long.parseLong(Tool.getValue(accessTimeNode));
         }

         long createTime = createTimeNode == null ? -1 :
                 Long.parseLong(Tool.getValue(createTimeNode));
         byte[] bytes = Encoder.decodeAsciiHex(val);

         bmap.put(name, bytes);
         VSBookmarkInfo info = new VSBookmarkInfo(name, type, user, readOnly, lastModifyTime, lastAccessTime,
                 createTime);
         info.setModifyTimeUnknown(modifyTimeNode == null);
         bookmarksInfo.put(name, info);
      }
   }

   /**
    * Get specified bookmark info.
    */
   public VSBookmarkInfo getBookmarkInfo(String name) {
      return bookmarksInfo.get(name);
   }

   /**
    * Set specified bookmark info.
    */
   public void setBookmarkInfo(String name, VSBookmarkInfo info) {
      bookmarksInfo.put(name, info);
   }

   /**
    * Get the string representation.
    * @return the string representation.
    */
   public String toString() {
      return "VSBookmark@" + super.hashCode() + "[" + user + ", " + identifier +
             ", " + bookmark + ", " + bmap + ", " + bookmarksInfo + "]";
   }

   public static String getLockKey(String identifier, String bookmarkOwner) {
      return "VSBookmarkKey_" + identifier + "_" + bookmarkOwner;
   }

   public static class DefaultBookmark {
      public DefaultBookmark(String name, IdentityID owner) {
         this.name = name;
         this.owner = owner;
      }

      public String getName() {
         return name;
      }

      public void setName(String name) {
         this.name = name;
      }

      public IdentityID getOwner() {
         return owner;
      }

      public void setOwner(IdentityID owner) {
         this.owner = owner;
      }

      public String toString() {
         return "[name:" + name + ", owner:" + owner + "]";
      }

      private String name;
      private IdentityID owner;
   }

   /**
    * Describes structural incompatibilities found between a stored bookmark state
    * and the current viewsheet definition. Two categories are detected:
    * <ul>
    *   <li>Missing assemblies — present in the bookmark state but absent from the viewsheet</li>
    *   <li>Type changes — assembly exists in both but its Java class has changed</li>
    * </ul>
    */
   public static class BookmarkIncompatibility {
      public BookmarkIncompatibility(List<String> missingAssemblies,
                                     List<String> typeChanges,
                                     boolean parseError)
      {
         this.missingAssemblies = Collections.unmodifiableList(missingAssemblies);
         this.typeChanges = Collections.unmodifiableList(typeChanges);
         this.parseError = parseError;
      }

      /** True when no incompatibilities were detected and no parse error occurred. */
      public boolean isEmpty() {
         return !parseError && missingAssemblies.isEmpty() && typeChanges.isEmpty();
      }

      /** Assembly names from the bookmark state that no longer exist in the current viewsheet. */
      public List<String> getMissingAssemblies() { return missingAssemblies; }

      /**
       * Assembly names present in both the bookmark state and the current viewsheet, but whose
       * Java class has changed (e.g. SelectionList replaced by a Chart).
       */
      public List<String> getTypeChanges() { return typeChanges; }

      /** True when the bookmark bytes could not be parsed at all. */
      public boolean isParseError() { return parseError; }

      private final List<String> missingAssemblies;
      private final List<String> typeChanges;
      private final boolean parseError;
   }

   // a text input has no nested assembly, so its state ends at the first closing tag
   private static final Pattern TEXT_INPUT_STATE = Pattern.compile(
      "(<assembly class=\"" + Pattern.quote(TextInputVSAssembly.class.getName()) +
      "\"><name><!\\[CDATA\\[(.*?)\\]\\]></name>)(.*?)</assembly>", Pattern.DOTALL);
   private static final Pattern ASSEMBLY_TOKEN = Pattern.compile(
      "<!\\[CDATA\\[.*?\\]\\]>|<assembly(?=[\\s>])[^>]*>|</assembly>", Pattern.DOTALL);
   private static final Pattern CLASS_ATTR = Pattern.compile("\\sclass=\"([^\"]*)\"");
   private static final String NAME_OPEN = "<name><![CDATA[";
   private static final String NAME_CLOSE = "]]></name>";
   private static final Pattern SELECTED_OBJECT_STATE = Pattern.compile(
      "<state_selectedObject[^>]*>.*?</state_selectedObject>", Pattern.DOTALL);
   private Map<String, Object> bmap; // bookmark map
   private String identifier; // viewsheet identifier
   private IdentityID user; // viewsheet user
   private DefaultBookmark bookmark; // user defined default bookmark
   private Map<String, VSBookmarkInfo> bookmarksInfo;

   private static final Logger LOG = LoggerFactory.getLogger(VSBookmark.class);
}
