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
package inetsoft.web.wiz;

import inetsoft.web.wiz.service.DatasourceNotFoundException;
import inetsoft.web.wiz.service.RenderNotReadyException;
import inetsoft.web.wiz.service.UnsupportedDatasourceException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

/**
 * Verifies that {@link WizControllerErrorHandler} maps a permission-denial {@code SecurityException}
 * thrown from a wiz controller to HTTP 403 — rather than the generic 500 it would produce without a
 * package-scoped advice (no other {@code @ControllerAdvice} covers {@code inetsoft.web.wiz}, and
 * {@code GlobalExceptionHandler} does not handle {@code SecurityException}).
 */
@Tag("core")
class WizControllerErrorHandlerTest {
   private MockMvc mvc;

   @BeforeEach
   void setUp() {
      mvc = standaloneSetup(new ThrowingController())
         .setControllerAdvice(new WizControllerErrorHandler())
         .build();
   }

   @Test
   void sreeSecurityExceptionMapsToForbidden() throws Exception {
      mvc.perform(get("/wiz-test/throw").param("type", "sree"))
         .andExpect(status().isForbidden())
         .andExpect(content().string(containsString("Forbidden")));
   }

   @Test
   void javaLangSecurityExceptionMapsToForbidden() throws Exception {
      mvc.perform(get("/wiz-test/throw").param("type", "lang"))
         .andExpect(status().isForbidden())
         .andExpect(content().string(containsString("Forbidden")));
   }

   /**
    * Confirms the shared advice benefits controllers with NO local catch-all of their own
    * (e.g. WorksheetAgentController, WorksheetGenerateController) — only DatasourceMetaApiController
    * has its own local override of this same handler, needed because a local
    * {@code @ExceptionHandler} always wins over this advice.
    */
   @Test
   void unsupportedDatasourceExceptionMapsToUnprocessableEntityWithDatasourceType() throws Exception {
      // Content negotiation here defaults to XML (no Accept header, no @ResponseBody producer
      // configured on the test double), so assert on substrings rather than exact JSON syntax —
      // mirrors the loose containsString checks the SecurityException cases above already use.
      mvc.perform(get("/wiz-test/throw").param("type", "unsupported"))
         .andExpect(status().isUnprocessableEntity())
         .andExpect(content().string(containsString("not supported")))
         .andExpect(content().string(containsString("datasourceType")))
         .andExpect(content().string(containsString("Mongo")));
   }

   /** A datasource name that is not registered is a bad request naming it, not a server error. */
   @Test
   void datasourceNotFoundExceptionMapsToBadRequestNamingTheDatasource() throws Exception {
      mvc.perform(get("/wiz-test/throw").param("type", "dsmissing"))
         .andExpect(status().isBadRequest())
         .andExpect(content().string(containsString("Data source 'NoSuchDatasource' not found.")))
         .andExpect(content().string(containsString("INVALID_ARGUMENT")));
   }

   /**
    * The wiz agent services express every input-validation failure as an
    * {@code IllegalArgumentException} carrying a caller-facing message (~75 sites across
    * {@code inetsoft.web.wiz.viewsheet} alone). Without a handler those fall through to a generic
    * 500 and the message is lost, so an agent driving the tools sees only
    * "Request failed with status code 500" for what is really a fixable bad request.
    */
   @Test
   void illegalArgumentExceptionMapsToBadRequestCarryingTheMessage() throws Exception {
      mvc.perform(get("/wiz-test/throw").param("type", "illegal"))
         .andExpect(status().isBadRequest())
         .andExpect(content().string(containsString("requires 'height'")));
   }

   /**
    * A pairing session whose principal no longer owns the runtime sheet. StyleBI throws
    * {@code InvalidUserException} from {@code WorksheetEngine.getSheet}, naming two client session
    * ids — unreadable, and it surfaced as a bare Tomcat 500 HTML page with no message at all.
    *
    * <p>Worth its own status because the remedy is specific and the agent can act on it: re-pair.
    * A 500 tells it to retry, which will fail identically forever. Found live: reads kept working
    * (they resolve the sheet through the pairing lookup) while every write failed, so the session
    * looked healthy right up to the point of the first mutation.
    */
   @Test
   void invalidUserExceptionMapsToConflictTellingTheAgentToRepair() throws Exception {
      mvc.perform(get("/wiz-test/throw").param("type", "invaliduser"))
         .andExpect(status().isConflict())
         .andExpect(content().string(containsString("no longer owns")))
         .andExpect(content().string(containsString("pairing code")));
   }

   /** An unknown/expired runtime id is a 404 naming the runtime, not the generic StyleBI-bug 500. */
   @Test
   void expiredSheetExceptionMapsToNotFoundNamingTheRuntime() throws Exception {
      String content = mvc.perform(get("/wiz-test/throw").param("type", "expiredsheet"))
         .andExpect(status().isNotFound())
         .andReturn().getResponse().getContentAsString();

      assertTrue(content.contains("ghost-runtime-1"), content);
      assertFalse(content.contains("StyleBI-side bug"), content);
   }

   /**
    * A capability that is declared but not wired up must say so, not 500. Without this the
    * refusal added to set_column_labels would reach the caller as an opaque server error, which
    * reads as a bug rather than a missing feature — and the whole point of refusing was to let an
    * agent surface the gap.
    */
   @Test
   void unsupportedOperationMapsToNotImplementedCarryingTheMessage() throws Exception {
      mvc.perform(get("/wiz-test/throw").param("type", "unsupported-op"))
         .andExpect(status().isNotImplemented())
         .andExpect(content().string(containsString("not supported yet")));
   }

   /**
    * A body Jackson cannot read at all.
    *
    * <p>Spring's resolver retries an unmatched exception against its <em>cause</em>, so a
    * {@code @JsonCreator} that throws {@code IllegalArgumentException} is already answered with
    * its message by the handler above — the first version of this test asserted exactly that and
    * passed without any new code, which is what gave it away.
    *
    * <p>The real gap is a failure raised by Jackson itself: a field given the wrong shape, whose
    * cause is a {@code JsonProcessingException} and matches nothing. That returned a **bodyless
    * 400**, so the caller saw "Request failed with status code 400" and nothing else —
    * indistinguishable from a bug in the tool. Found live on local-1201, where the documented
    * {@code align: "center"} hit precisely this.
    */
   @Test
   void anUnreadableBodyReportsWhyRatherThanAnEmpty400() throws Exception {
      String content = mvc.perform(get("/wiz-test/throw").param("type", "unreadable"))
         .andExpect(status().isBadRequest())
         .andReturn().getResponse().getContentAsString();

      assertTrue(content.contains("could not be read"),
                 "the 400 must say the body was unreadable, got: [" + content + "]");
      assertTrue(content.contains("align"),
                 "and must name the field Jackson choked on, got: [" + content + "]");
   }

   /**
    * A body Jackson cannot bind must be refused naming the field by its path, with indexes, and
    * without Java class names: Jackson's own first line names no field.
    */
   @Test
   void anUnreadableBodyNamesTheOffendingFieldPath() throws Exception {
      String nested = mvc.perform(get("/wiz-test/throw").param("type", "unreadable-nested"))
         .andExpect(status().isBadRequest())
         .andReturn().getResponse().getContentAsString();
      assertTrue(nested.contains("'customLookups[0].jsonPath'"),
                 "must name the nested field path, got: [" + nested + "]");
      assertFalse(nested.contains("java.lang") || nested.contains("Cannot deserialize"),
                  "must not leak Java class names, got: [" + nested + "]");

      String element = mvc.perform(get("/wiz-test/throw").param("type", "unreadable-element"))
         .andExpect(status().isBadRequest())
         .andReturn().getResponse().getContentAsString();
      assertTrue(element.contains("'lookup[0]'"),
                 "must name the list element, got: [" + element + "]");
   }

   /**
    * The captured composer error must reach the caller. {@code CommandErrorException} extends
    * {@code Exception} and had no handler, so the mechanism this whole feature exists to add —
    * turning a silently-dispatched composer ERROR into something the caller can see — captured
    * the text and then lost it to a generic 500 reading "Internal Server Error".
    *
    * <p>409 rather than 400: the request was well-formed and the composer refused it, which is a
    * conflict with the sheet's state, not a malformed call. {@code getErrors()} is surfaced as its
    * own field because the composer often reports several and joining them loses the boundaries.
    */
   @Test
   void commandErrorExceptionReportsTheCapturedComposerErrors() throws Exception {
      String content = mvc.perform(get("/wiz-test/throw").param("type", "commanderror"))
         .andExpect(status().isConflict())
         .andReturn().getResponse().getContentAsString();

      assertTrue(content.contains("dependency cycle"),
                 "the captured composer text must reach the caller, got: [" + content + "]");
      assertTrue(content.contains("name is already in use"),
                 "every captured error must survive, got: [" + content + "]");
   }

   /**
    * A render that has not finished yet is not a failure — {@code ScriptImageService} raises
    * {@code RenderNotReadyException} deliberately, after its own retries, and carries the seconds
    * to wait. Unmapped it fell to the catch-all below and came back as the generic server-bug
    * message, which tells the caller <em>retrying will fail the same way</em> — the exact inverse
    * of what the exception says. 503 with {@code Retry-After} is the honest answer.
    */
   @Test
   void renderNotReadyMapsToServiceUnavailableWithARetryAfterHeader() throws Exception {
      String content = mvc.perform(get("/wiz-test/throw").param("type", "notready"))
         .andExpect(status().isServiceUnavailable())
         .andExpect(header().string("Retry-After", "2"))
         .andReturn().getResponse().getContentAsString();

      assertTrue(content.contains("retry after 2s"),
                 "the exception's own wait must reach the caller, got: [" + content + "]");
      assertTrue(content.contains("RENDER_NOT_READY"),
                 "the errorCode kept from the removed local handler must survive, got: [" +
                 content + "]");
      assertFalse(content.contains("retrying will fail"),
                  "and it must not carry the catch-all's do-not-retry advice, got: [" + content + "]");
   }

   /**
    * Bug #80102: a worksheet table that is still loading is not a chart. The response keeps the
    * RENDER_NOT_READY code and the Retry-After header but must not talk about a chart image or a
    * graph; the chart path (above) keeps its own text.
    */
   @Test
   void tableNotReadyKeepsCodeAndRetryAfterButUsesNoChartWording() throws Exception {
      String content = mvc.perform(get("/wiz-test/throw").param("type", "tablenotready"))
         .andExpect(status().isServiceUnavailable())
         .andExpect(header().string("Retry-After", "15"))
         .andReturn().getResponse().getContentAsString();

      assertTrue(content.contains("RENDER_NOT_READY"), content);
      assertTrue(content.contains("retry after 15s"), content);
      assertTrue(content.contains("Table data not ready"), content);
      assertFalse(content.contains("Chart"), content);
      assertFalse(content.contains("graph"), content);
      assertFalse(content.contains("retrying will fail"), content);
   }

   /**
    * Bug #80102: refresh_data {table} restarts the read on every call, so its not-ready answer
    * must not promise that a repeat call succeeds, and must carry no chart wording. Code and
    * Retry-After stay.
    */
   @Test
   void tableRefreshNotReadyDoesNotPromiseConvergenceNorUseChartWording() throws Exception {
      String content = mvc.perform(get("/wiz-test/throw").param("type", "tablerefreshnotready"))
         .andExpect(status().isServiceUnavailable())
         .andExpect(header().string("Retry-After", "15"))
         .andReturn().getResponse().getContentAsString();

      assertTrue(content.contains("RENDER_NOT_READY"), content);
      assertTrue(content.contains("Table refresh did not finish within 15s"), content);
      assertFalse(content.contains("should succeed"), content);
      assertFalse(content.contains("Chart"), content);
      assertFalse(content.contains("graph"), content);
      assertFalse(content.contains("retrying will fail"), content);
   }

   /**
    * Bug #77597: a second export of a runtime viewsheet while another one still holds the
    * Bug #77227 export claim. That is a wait, not a failure, so it must come back as 503 with a
    * {@code Retry-After}, not the catch-all's 500 that says retrying will fail the same way.
    */
   @Test
   void exportInProgressMapsToServiceUnavailableWithARetryAfterHeader() throws Exception {
      String content = mvc.perform(get("/wiz-test/throw").param("type", "exportinprogress"))
         .andExpect(status().isServiceUnavailable())
         .andExpect(header().string("Retry-After", "2"))
         .andReturn().getResponse().getContentAsString();

      assertTrue(content.contains("Exporting Dashboard in progress"),
                 "the export-in-progress message must reach the caller, got: [" + content + "]");
      assertTrue(content.contains("EXPORT_IN_PROGRESS"),
                 "the errorCode must be present, got: [" + content + "]");
      assertTrue(content.contains("retry after 2s"),
                 "the body must carry the same wait as the header, got: [" + content + "]");
      assertFalse(content.contains("retrying will fail"),
                  "and it must not carry the catch-all's do-not-retry advice, got: [" + content + "]");
   }

   /** Bug #83364: an abandoned image render holds the claim; the 2 s retry promise is false. */
   @Test
   void exportInProgressHeldByAnAbandonedRenderNamesItAndDropsTheTwoSecondPromise()
      throws Exception
   {
      String content = mvc.perform(get("/wiz-test/throw").param("type", "renderholds"))
         .andExpect(status().isServiceUnavailable())
         .andReturn().getResponse().getContentAsString();

      assertTrue(content.contains("get_viewsheet_image"), content);
      assertTrue(content.contains("EXPORT_IN_PROGRESS"), content);
      assertFalse(content.contains("retry after 2s"), content);
      assertFalse(content.contains("should succeed once"), content);
   }

   /**
    * Only the export-in-progress subtype is retryable. A plain {@code MessageException} is used
    * throughout core for permanent user-facing errors, so it keeps its old mapping.
    */
   @Test
   void aPlainMessageExceptionKeepsTheCatchAllMapping() throws Exception {
      mvc.perform(get("/wiz-test/throw").param("type", "message"))
         .andExpect(status().isInternalServerError())
         .andExpect(header().doesNotExist("Retry-After"))
         .andExpect(content().string(containsString("unexpected server error")));
   }

   /**
    * A dependency cycle refused by the viewsheet dependency check (Bug #81884) is a conflict with
    * the sheet's state, not a server bug: it must answer 409 with the cycle message and not the
    * catch-all's "StyleBI-side bug, retrying will fail the same way".
    */
   @Test
   void aDependencyCycleMapsToConflictCarryingTheCycleMessage() throws Exception {
      mvc.perform(get("/wiz-test/throw").param("type", "invaliddep"))
         .andExpect(status().isConflict())
         .andExpect(content().string(containsString("Dependency cycle found!")))
         .andExpect(content().string(containsString("INVALID_DEPENDENCY")))
         .andExpect(content().string(org.hamcrest.Matchers.not(
            containsString("StyleBI-side bug"))));
   }

   /**
    * The cycle path is not in the exception message (the native Composer shows it as is), so the
    * Wiz refusal adds it, which is what names the assemblies to the caller.
    */
   @Test
   void aDependencyCycleRefusalNamesTheAssembliesOnTheCycle() throws Exception {
      mvc.perform(get("/wiz-test/throw").param("type", "invaliddepcycle"))
         .andExpect(status().isConflict())
         .andExpect(content().string(containsString(
            "Dependency cycle found! Cycle: SelectionList1 -> JT -> TA -> SelectionList1.")))
         .andExpect(content().string(containsString("INVALID_DEPENDENCY")));
   }

   /**
    * Any exception none of the handlers above recognize — an NPE deep in a binding/viewsheet
    * service, for example — must still come back as JSON 500, not fall through to Tomcat's own
    * default HTML error page (which ignores the client's {@code Accept: application/json} header
    * and leaks a raw, multi-KB stack-trace dump instead of a clean error).
    */
   @Test
   void anUnrecognizedExceptionMapsToInternalServerErrorWithJsonBody() throws Exception {
      mvc.perform(get("/wiz-test/throw").param("type", "unexpected"))
         .andExpect(status().isInternalServerError())
         .andExpect(content().string(containsString("unexpected server error")));
   }

   /**
    * A {@code ResponseStatusException} must answer with its own status and reason. Before the
    * dedicated handler it fell into the catch-all and every 400/403/404/422 the wiz controllers
    * raise came back as a generic 500 with the reason discarded (Bug #78347).
    */
   @Test
   void aResponseStatusExceptionKeepsItsStatusAndReason() throws Exception {
      mvc.perform(get("/wiz-test/throw").param("type", "rse400"))
         .andExpect(status().isBadRequest())
         .andExpect(content().string(containsString("name is required")));
      mvc.perform(get("/wiz-test/throw").param("type", "rse401"))
         .andExpect(status().isUnauthorized())
         .andExpect(content().string(containsString("Authentication required")));
      mvc.perform(get("/wiz-test/throw").param("type", "rse403"))
         .andExpect(status().isForbidden())
         .andExpect(content().string(containsString("pairing is disabled")));
      mvc.perform(get("/wiz-test/throw").param("type", "rse422"))
         .andExpect(status().isUnprocessableEntity())
         .andExpect(content().string(containsString("cannot be processed")));
   }

   @Test
   void aResponseStatusExceptionWithoutAReasonFallsBackToTheStatusPhrase() throws Exception {
      mvc.perform(get("/wiz-test/throw").param("type", "rse404"))
         .andExpect(status().isNotFound())
         .andExpect(content().string(containsString("Not Found")));
   }

   @Test
   void aResponseStatusExceptionKeepsItsHeaders() throws Exception {
      mvc.perform(get("/wiz-test/throw").param("type", "rse405"))
         .andExpect(status().isMethodNotAllowed())
         .andExpect(header().string("Allow", "POST"));
   }

   @Test
   void anIllegalArgumentExceptionStillAnswersBadRequestWithItsMessage() throws Exception {
      mvc.perform(get("/wiz-test/throw").param("type", "illegal"))
         .andExpect(status().isBadRequest())
         .andExpect(content().string(containsString("requires 'height'")));
   }

   public record Spec(String url, String jsonPath, String key) {
   }

   public record Body(java.util.List<String> lookup, java.util.List<Spec> customLookups) {
   }

   @RestController
   private static class ThrowingController {
      @GetMapping("/wiz-test/throw")
      public String throwIt(@RequestParam("type") String type) throws Exception {
         if("sree".equals(type)) {
            throw new inetsoft.sree.security.SecurityException("denied");
         }

         if("unsupported".equals(type)) {
            throw new UnsupportedDatasourceException("MongoDB REST", "Mongo");
         }

         if("dsmissing".equals(type)) {
            throw new DatasourceNotFoundException("NoSuchDatasource");
         }

         if("illegal".equals(type)) {
            throw new IllegalArgumentException("Edit op 'resize_title' requires 'height'.");
         }

         if("commanderror".equals(type)) {
            throw new inetsoft.web.wiz.dispatch.CommandErrorException(
               java.util.List.of("dependency cycle", "name is already in use"));
         }

         if("unreadable".equals(type)) {
            // Jackson's own failure, not ours: nothing in the cause chain is an
            // IllegalArgumentException, so no handler matched and the 400 came back empty.
            throw new org.springframework.http.converter.HttpMessageNotReadableException(
               "JSON parse error",
               com.fasterxml.jackson.databind.exc.MismatchedInputException.from(
                  (com.fasterxml.jackson.core.JsonParser) null, String.class,
                  "Cannot construct instance of AlignmentInfo from String value 'center' " +
                  "(field \"align\")"),
               new org.springframework.mock.http.MockHttpInputMessage(new byte[0]));
         }

         if("unreadable-nested".equals(type) || "unreadable-element".equals(type)) {
            String json = "unreadable-nested".equals(type) ?
               "{\"customLookups\":[{\"jsonPath\":{}}]}" : "{\"lookup\":[{}]}";

            try {
               new com.fasterxml.jackson.databind.ObjectMapper().readValue(json, Body.class);
            }
            catch(com.fasterxml.jackson.databind.JsonMappingException ex) {
               throw new org.springframework.http.converter.HttpMessageNotReadableException(
                  "JSON parse error", ex,
                  new org.springframework.mock.http.MockHttpInputMessage(new byte[0]));
            }
         }

         if("unsupported-op".equals(type)) {
            throw new UnsupportedOperationException(
               "Renaming column headers is not supported yet.");
         }

         if("expiredsheet".equals(type)) {
            throw new inetsoft.report.composition.ExpiredSheetException("ghost-runtime-1", null);
         }

         if("invaliduser".equals(type)) {
            throw new inetsoft.util.InvalidUserException(
               "Invalid user found: Principal[Client[admin@172.18.0.1@a2f160d8]] instead of " +
               "Principal[Client[admin@172.18.0.1@ab0096b3]]", () -> "admin");
         }

         if("notready".equals(type)) {
            throw new RenderNotReadyException(2);
         }

         if("tablenotready".equals(type)) {
            throw new RenderNotReadyException(15, RenderNotReadyException.Subject.TABLE);
         }

         if("tablerefreshnotready".equals(type)) {
            throw new RenderNotReadyException(15, RenderNotReadyException.Subject.TABLE_REFRESH);
         }

         if("exportinprogress".equals(type)) {
            throw new inetsoft.web.viewsheet.service.ExportInProgressException(
               "Exporting Dashboard in progress, please wait...",
               inetsoft.util.log.LogLevel.INFO, false);
         }

         if("renderholds".equals(type)) {
            throw new inetsoft.web.wiz.service.WizRenderHoldsExportException();
         }

         if("message".equals(type)) {
            throw new inetsoft.util.MessageException("Some permanent user-facing error.");
         }

         if(type.startsWith("rse")) {
            switch(type) {
            case "rse400":
               throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "name is required");
            case "rse401":
               throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
            case "rse403":
               throw new ResponseStatusException(
                  HttpStatus.FORBIDDEN, "Sheet agent pairing is disabled");
            case "rse404":
               throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            case "rse405":
               throw new ResponseStatusException(HttpStatus.METHOD_NOT_ALLOWED, null) {
                  @Override
                  public HttpHeaders getHeaders() {
                     HttpHeaders headers = new HttpHeaders();
                     headers.set(HttpHeaders.ALLOW, "POST");
                     return headers;
                  }
               };
            default:
               throw new ResponseStatusException(
                  HttpStatus.UNPROCESSABLE_ENTITY, "The request cannot be processed");
            }
         }

         if("invaliddep".equals(type)) {
            throw new inetsoft.uql.asset.InvalidDependencyException("Dependency cycle found!");
         }

         if("invaliddepcycle".equals(type)) {
            throw new inetsoft.uql.asset.InvalidDependencyException(
               "Dependency cycle found!",
               java.util.List.of("SelectionList1", "JT", "TA", "SelectionList1"));
         }

         if("unexpected".equals(type)) {
            throw new NullPointerException("boom");
         }

         throw new java.lang.SecurityException("denied");
      }
   }
}
