"""Tests for file_slow_test_failure.py. Run: python3 -m unittest -v test_file_slow_test_failure

Each test serves canned GitHub and Redmine responses from one local stub server and
checks the issue the script posts (or that it posts none).
"""
import http.server
import json
import os
import subprocess
import tempfile
import threading
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
SCRIPT = os.path.join(HERE, "file_slow_test_failure.py")
STAGES = ("Build core and its dependencies|Slow core tests|Slow tests in server and "
          "inetsoft-rest|Lockcycle suite with the pool off")

VERSIONS = {"versions": [{"id": 51, "name": "stylebi-2.1.0", "status": "open"},
                         {"id": 54, "name": "stylebi-2.0.0", "status": "open"},
                         {"id": 7, "name": "stylebi-1.9.0", "status": "closed"}]}
SHA = "0123456789abcdef0123456789abcdef01234567"


def open_slow_bug(iid, branch="main", sha=SHA, header="Slow tests failure:"):
    return {"id": iid, "status": {"id": 3, "is_closed": False},
            "description": "%s https://github.com/example/repo/actions/runs/1\n"
                           "Branch: %s   Commit: %s\nx" % (header, branch, sha)}


def jobs(*steps, job_name="slow-tests"):
    return {"jobs": [{"name": job_name, "status": "in_progress",
                      "steps": [{"name": n, "conclusion": c} for n, c in steps]}]}


SUREFIRE_FAIL = """<?xml version="1.0" encoding="UTF-8"?>
<testsuite name="{cls}" tests="3" failures="1" errors="1" skipped="0">
  <testcase classname="{cls}" name="passes" time="0.1"/>
  <testcase classname="{cls}" name="testTiming" time="0.2">
    <failure message="expected: &lt;3&gt; but was: &lt;0&gt;" type="org.opentest4j.AssertionFailedError">trace</failure>
  </testcase>
  <testcase classname="{cls}" name="testStress(int)[1]" time="0.2">
    <error message="NPE&#10;second line" type="java.lang.NullPointerException">trace</error>
  </testcase>
</testsuite>
"""

SUREFIRE_PASS = """<?xml version="1.0" encoding="UTF-8"?>
<testsuite name="{cls}" tests="1" failures="0" errors="0" skipped="0">
  <testcase classname="{cls}" name="ok" time="0.1"/>
</testsuite>
"""


class Stub:
    """One server for both APIs; records every request."""

    def __init__(self, jobs_body, issue_status=201, jobs_status=200, open_issues=(),
                 post_statuses=None, post_errors=None):
        outer = self
        self.requests = []
        statuses = list(post_statuses or [])
        post_errors = list(post_errors or [])

        class Handler(http.server.BaseHTTPRequestHandler):
            def _send(self, status, obj):
                data = json.dumps(obj).encode()
                self.send_response(status)
                self.send_header("Content-Type", "application/json")
                self.send_header("Content-Length", str(len(data)))
                self.end_headers()
                self.wfile.write(data)

            def _record(self, method, body=None):
                outer.requests.append((method, self.path,
                                       {k.lower(): v for k, v in self.headers.items()}, body))

            def do_GET(self):
                self._record("GET")
                if "/actions/runs/" in self.path:
                    self._send(jobs_status, jobs_body)
                elif self.path.startswith("/projects/1/versions.json"):
                    self._send(200, VERSIONS)
                elif self.path.startswith("/issues.json"):
                    self._send(200, {"issues": list(open_issues),
                                     "total_count": len(open_issues)})
                else:
                    self._send(404, {})

            def do_POST(self):
                n = int(self.headers.get("Content-Length", 0))
                self._record("POST", json.loads(self.rfile.read(n)))
                status = statuses.pop(0) if statuses else issue_status
                errors = post_errors.pop(0) if post_errors else ["Tracker is invalid"]
                self._send(status, {"issue": {"id": 90001}} if status == 201
                           else {"errors": errors})

            def do_PUT(self):
                n = int(self.headers.get("Content-Length", 0))
                self._record("PUT", json.loads(self.rfile.read(n)))
                self.send_response(204)
                self.end_headers()

            def log_message(self, *args):
                pass

        self.server = http.server.HTTPServer(("127.0.0.1", 0), Handler)
        self.url = "http://127.0.0.1:%d" % self.server.server_port

    def __enter__(self):
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)
        self.thread.start()
        return self

    def __exit__(self, *exc):
        self.server.shutdown()
        self.server.server_close()
        self.thread.join()

    def posts(self):
        return [r for r in self.requests if r[0] == "POST"]

    def puts(self):
        return [r for r in self.requests if r[0] == "PUT"]


class FileSlowTestFailureTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.ws = self.tmp.name
        self.summary = os.path.join(self.ws, "summary.md")

    def tearDown(self):
        self.tmp.cleanup()

    def report(self, module, cls, template=SUREFIRE_FAIL, dirname="surefire-reports"):
        d = os.path.join(self.ws, module, "target", dirname)
        os.makedirs(d, exist_ok=True)
        with open(os.path.join(d, "TEST-%s.xml" % cls), "w") as f:
            f.write(template.format(cls=cls))

    def run_script(self, url, **extra):
        env = {k: v for k, v in os.environ.items() if not k.startswith(("GITHUB_", "REDMINE_"))}
        env.update(GITHUB_API_URL=url, GITHUB_SERVER_URL="https://github.com",
                   GITHUB_REPOSITORY="example/repo", GITHUB_RUN_ID="777",
                   GITHUB_RUN_ATTEMPT="1", GITHUB_TOKEN="gh-token",
                   GITHUB_REF_NAME="main", GITHUB_STEP_SUMMARY=self.summary,
                   GITHUB_JOB="slow-tests", BUILT_SHA=SHA, VERSION_LINE="2.1",
                   SLOW_STAGES=STAGES, REDMINE_URL=url, REDMINE_API_KEY="rm-key",
                   WORKSPACE=self.ws)
        env.update(extra)
        return subprocess.run(["python3", SCRIPT], env=env, capture_output=True, text=True,
                              timeout=60)

    def only_issue(self, stub):
        posts = stub.posts()
        self.assertEqual(len(posts), 1, stub.requests)
        method, path, headers, body = posts[0]
        self.assertEqual(path, "/issues.json")
        self.assertEqual(headers.get("x-redmine-api-key"), "rm-key")
        return body["issue"]

    def test_test_failure_files_one_bug_with_the_marker_header(self):
        self.report("core", "inetsoft.util.SlowTimingTest")
        self.report("core", "inetsoft.mv.MVStressTest")
        self.report("core", "inetsoft.util.GreenTest", SUREFIRE_PASS)
        with Stub(jobs(("Checkout repository", "success"), ("Slow core tests", "failure"),
                       ("Slow tests in server and inetsoft-rest", "success"))) as s:
            proc = self.run_script(s.url)
            self.assertEqual(proc.returncode, 0, proc.stdout + proc.stderr)
            issue = self.only_issue(s)
        lines = issue["description"].splitlines()
        self.assertEqual(lines[0],
                         "Slow tests failure: https://github.com/example/repo/actions/runs/777")
        self.assertEqual(lines[1],
                         "Branch: main   Commit: 0123456789abcdef0123456789abcdef01234567")
        self.assertEqual(lines[2],
                         "Slow test cause signatures: "
                         "slow-cause:test:inetsoft.mv.MVStressTest "
                         "slow-cause:test:inetsoft.util.SlowTimingTest")
        desc = issue["description"]
        self.assertIn("inetsoft.util.SlowTimingTest#testTiming: expected: <3> but was: <0>", desc)
        self.assertIn("#testStress(int)[1]", desc)
        self.assertNotIn("second line", desc)
        self.assertNotIn("GreenTest", desc)
        self.assertIn("./mvnw -pl core test '-Dsurefire.groups=core | slow' "
                      "-Dtest='inetsoft.util.SlowTimingTest'", desc)
        self.assertNotIn("lockcycle.pool", desc)
        self.assertIn("inetsoft-technology/stylebi", desc)
        self.assertEqual(issue["project_id"], 1)
        self.assertEqual(issue["tracker_id"], 1)
        self.assertEqual(issue["category_id"], 5)
        self.assertNotIn("assigned_to_id", issue)
        self.assertNotIn("status_id", issue)
        self.assertEqual(issue["fixed_version_id"], 51)
        self.assertEqual(issue["custom_fields"], [{"id": 1, "value": "51"}])
        self.assertEqual(issue["tag_list"], ["slow-test-failure"])
        self.assertTrue(issue["subject"].startswith(
            "<ai-report> Slow tests main: Slow core tests failed (4 failing tests in 2 classes)"))
        with open(self.summary) as f:
            self.assertIn("90001", f.read())

    def test_jobs_request_names_this_run_attempt_and_sends_the_token(self):
        self.report("core", "a.BTest")
        with Stub(jobs(("Slow core tests", "failure"))) as s:
            self.run_script(s.url, GITHUB_RUN_ATTEMPT="2")
            gets = [r for r in s.requests if "/actions/runs/" in r[1]]
        self.assertEqual(gets[0][1],
                         "/repos/example/repo/actions/runs/777/attempts/2/jobs?per_page=100")
        self.assertEqual(gets[0][2].get("authorization"), "Bearer gh-token")

    def test_a_failed_setup_step_files_nothing(self):
        with Stub(jobs(("Checkout repository", "success"), ("Set up JDK 21", "failure"))) as s:
            proc = self.run_script(s.url)
            self.assertEqual(proc.returncode, 0, proc.stderr)
            self.assertEqual(s.posts(), [])
        self.assertIn("Set up JDK 21", proc.stdout)

    def test_every_failed_stage_is_named_and_gets_a_step_signature_without_reports(self):
        with Stub(jobs(("Slow core tests", "failure"),
                       ("Slow tests in server and inetsoft-rest", "failure"),
                       ("File Redmine bug for the failure", "failure"))) as s:
            proc = self.run_script(s.url)
            self.assertEqual(proc.returncode, 0, proc.stderr)
            issue = self.only_issue(s)
        self.assertEqual(issue["description"].splitlines()[2],
                         "Slow test cause signatures: slow-cause:step:Slow_core_tests "
                         "slow-cause:step:Slow_tests_in_server_and_inetsoft-rest")
        self.assertIn('steps "Slow core tests", "Slow tests in server and inetsoft-rest"',
                      issue["description"])
        self.assertIn("no test failures reported", issue["subject"])

    def test_nopool_reports_reproduce_with_the_pool_off_and_other_modules_use_groups(self):
        self.report("core", "inetsoft.lockcycle.CycleTest", dirname="surefire-reports-nopool")
        self.report("server", "inetsoft.server.SlowServerTest")
        with Stub(jobs(("Slow tests in server and inetsoft-rest", "failure"),
                       ("Lockcycle suite with the pool off", "failure"))) as s:
            self.run_script(s.url)
            desc = self.only_issue(s)["description"]
        self.assertIn("./mvnw -pl core test '-Dsurefire.groups=core | slow' "
                      "-Dlockcycle.pool=false -Dtest='inetsoft.lockcycle.CycleTest'", desc)
        self.assertIn("inetsoft.lockcycle.CycleTest#testTiming (lockcycle.pool=false):", desc)
        self.assertEqual(desc.splitlines()[2],
                         "Slow test cause signatures: "
                         "slow-cause:test-nopool:inetsoft.lockcycle.CycleTest "
                         "slow-cause:test:inetsoft.server.SlowServerTest")
        self.assertIn("./mvnw -pl server test -Dsurefire.excludedGroups=integration,endpoints "
                      "-Dgroups=slow -Dtest='inetsoft.server.SlowServerTest'", desc)

    def test_one_class_failing_with_the_pool_on_and_off_gets_both_signatures(self):
        self.report("core", "inetsoft.lockcycle.CycleTest", dirname="surefire-reports-slow")
        self.report("core", "inetsoft.lockcycle.CycleTest", dirname="surefire-reports-nopool")
        with Stub(jobs(("Slow core tests", "failure"),
                       ("Lockcycle suite with the pool off", "failure"))) as s:
            self.run_script(s.url)
            issue = self.only_issue(s)
        self.assertEqual(issue["description"].splitlines()[2],
                         "Slow test cause signatures: "
                         "slow-cause:test-nopool:inetsoft.lockcycle.CycleTest "
                         "slow-cause:test:inetsoft.lockcycle.CycleTest")
        self.assertIn("1 class)", issue["subject"])

    def test_unknown_failed_step_still_files_when_the_jobs_api_fails(self):
        self.report("core", "a.BTest")
        with Stub({"message": "nope"}, jobs_status=500) as s:
            proc = self.run_script(s.url)
            self.assertEqual(proc.returncode, 0, proc.stderr)
            issue = self.only_issue(s)
        self.assertIn("slow-cause:test:a.BTest", issue["description"].splitlines()[2])
        self.assertIn("unknown failed", issue["subject"])

    def test_missing_or_closed_version_files_without_version_fields(self):
        for line in ("9.9", "1.9"):
            self.report("core", "a.BTest")
            with Stub(jobs(("Slow core tests", "failure"))) as s:
                proc = self.run_script(s.url, VERSION_LINE=line)
                self.assertEqual(proc.returncode, 0, proc.stderr)
                issue = self.only_issue(s)
            self.assertNotIn("fixed_version_id", issue)
            self.assertNotIn("custom_fields", issue)
            self.assertIn("stylebi-%s.0" % line, issue["description"])

    def test_redmine_rejection_fails_the_step_without_leaking_the_key(self):
        self.report("core", "a.BTest")
        with Stub(jobs(("Slow core tests", "failure")), issue_status=422) as s:
            proc = self.run_script(s.url)
        self.assertNotEqual(proc.returncode, 0)
        self.assertIn("::warning", proc.stdout)
        self.assertIn("Tracker is invalid", proc.stdout)
        self.assertNotIn("rm-key", proc.stdout + proc.stderr)

    def test_missing_api_key_fails_without_posting(self):
        self.report("core", "a.BTest")
        with Stub(jobs(("Slow core tests", "failure"))) as s:
            proc = self.run_script(s.url, REDMINE_API_KEY="")
            self.assertEqual(s.posts(), [])
        self.assertNotEqual(proc.returncode, 0)
        self.assertIn("REDMINE_API_KEY", proc.stdout)

    def test_long_test_lists_are_capped(self):
        for i in range(40):
            self.report("core", "a.Many%02dTest" % i)
        with Stub(jobs(("Slow core tests", "failure"))) as s:
            self.run_script(s.url)
            desc = self.only_issue(s)["description"]
        self.assertIn("more failing tests not listed", desc)
        self.assertEqual(len(desc.splitlines()[2].split()) - 4, 40)
        self.assertLess(len(desc), 20000)

    def test_same_branch_and_commit_adds_a_note_instead_of_a_new_bug(self):
        self.report("core", "a.BTest")
        # A CI build bug for the same sha is not this workflow's bug.
        with Stub(jobs(("Slow core tests", "failure")),
                  open_issues=[open_slow_bug(81000, header="CI build failure:"),
                               open_slow_bug(81111, branch="v2.0.x"),
                               open_slow_bug(81234)]) as s:
            proc = self.run_script(s.url, GITHUB_RUN_ID="888")
            self.assertEqual(proc.returncode, 0, proc.stdout + proc.stderr)
            self.assertEqual(s.posts(), [])
            puts = s.puts()
            search = [r for r in s.requests if r[1].startswith("/issues.json")][0][1]
        self.assertIn(SHA, search)
        self.assertEqual(len(puts), 1)
        self.assertEqual(puts[0][1], "/issues/81234.json")
        note = puts[0][3]["issue"]["notes"]
        self.assertIn("https://github.com/example/repo/actions/runs/888", note)
        self.assertIn("Slow test cause signatures: slow-cause:test:a.BTest", note)

    def test_another_commit_still_files_a_new_bug(self):
        self.report("core", "a.BTest")
        with Stub(jobs(("Slow core tests", "failure")),
                  open_issues=[open_slow_bug(81234, sha="f" * 40)]) as s:
            self.run_script(s.url)
            self.only_issue(s)
            self.assertEqual(s.puts(), [])

    def test_a_refused_target_version_is_retried_without_only_that_field(self):
        self.report("core", "a.BTest")
        with Stub(jobs(("Slow core tests", "failure")), post_statuses=[422, 201],
                  post_errors=[["Target version is not included in the list"]]) as s:
            proc = self.run_script(s.url)
            posts = s.posts()
        self.assertEqual(proc.returncode, 0, proc.stdout)
        self.assertEqual(len(posts), 2)
        retry = posts[1][3]["issue"]
        self.assertNotIn("fixed_version_id", retry)
        self.assertEqual(retry["custom_fields"], [{"id": 1, "value": "51"}])
        self.assertIn("Target Version is not set", retry["description"])


if __name__ == "__main__":
    unittest.main()
