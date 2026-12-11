#!/usr/bin/env python3
"""Files a Redmine bug for a failed Slow Tests run (.github/workflows/slow-tests.yml).

Modeled on the enterprise Build workflow's filer. The bug's description starts with the three
lines that the enterprise repo's .claude/workflow-shared/slow-test-failures.md reads to
recognize a slow-test bug and find its duplicates, so keep the two in step:

    Slow tests failure: <run url>
    Branch: <branch>   Commit: <community sha>
    Slow test cause signatures: <signature> ...

A failed setup step (checkout, JDK, cache) is infrastructure and files nothing. Any other
failure files one bug, or adds a note to the open bug already filed for the same branch and
commit; the debug workflows reject duplicates and infrastructure failures that reach a test
step. Uses only the standard library.

Environment:
    REDMINE_API_KEY  required; without it nothing is filed and the step fails
    REDMINE_URL      default https://issues.inetsoft.com
    SLOW_STAGES      "|"-separated names of the steps that count as a failure worth a bug
    BUILD_BRANCH     the branch the run tested (default GITHUB_REF_NAME)
    BUILT_SHA        the commit the run tested (default GITHUB_SHA)
    VERSION_LINE     "<major>.<minor>" from pom.xml; picks the Redmine version stylebi-<line>.0
    WORKSPACE        where to look for surefire reports (default the working directory)

Surefire reports are read from every <module>/target/surefire-reports* directory. A directory
named surefire-reports-nopool holds the lockcycle suite's run with -Dlockcycle.pool=false: its
failing classes get a slow-cause:test-nopool:<class> signature, and its reproduce lines carry
that flag.
"""
import json
import os
import sys
import urllib.error
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET

PROJECT_ID = 1
TRACKER_ID = 1
# Category and Reported Version are required in the Product project. No category fits a
# test failure, so these go to "Other", as the enterprise CI bugs do.
CATEGORY_ID = 5
REPORTED_VERSION_FIELD = 1
TAG = "slow-test-failure"
HEADER = "Slow tests failure:"
SIGNATURES = "Slow test cause signatures:"
MAX_LISTED = 30
MAX_MESSAGE = 200
NOPOOL_DIR = "surefire-reports-nopool"


def env(name, default=""):
    return os.environ.get(name, default)


def warn(msg):
    print("::warning title=Redmine bug::" + msg)


def request(url, headers, data=None, timeout=30, method=None):
    body = json.dumps(data).encode() if data is not None else None
    h = dict(headers)
    if body is not None:
        h["Content-Type"] = "application/json"
    req = urllib.request.Request(url, data=body, headers=h,
                                 method=method or ("POST" if body is not None else "GET"))
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            return resp.status, json.loads(resp.read() or b"{}")
    except urllib.error.HTTPError as e:
        try:
            return e.code, json.loads(e.read() or b"{}")
        except ValueError:
            return e.code, {}


def failed_steps():
    """Names of this job's failed steps in order, or None when the API can't tell."""
    url = "%s/repos/%s/actions/runs/%s/attempts/%s/jobs?per_page=100" % (
        env("GITHUB_API_URL", "https://api.github.com"), env("GITHUB_REPOSITORY"),
        env("GITHUB_RUN_ID"), env("GITHUB_RUN_ATTEMPT", "1"))
    try:
        status, data = request(url, {"Authorization": "Bearer " + env("GITHUB_TOKEN"),
                                     "Accept": "application/vnd.github+json"})
    except (OSError, ValueError) as e:
        print("Could not read the run's jobs: %s" % e)
        return None
    if status != 200:
        print("Could not read the run's jobs: HTTP %s" % status)
        return None
    jobs = data.get("jobs", [])
    mine = [j for j in jobs if j.get("name") == env("GITHUB_JOB")] or jobs
    steps = [s.get("name") for job in mine for s in job.get("steps", [])
             if s.get("conclusion") == "failure"]
    return steps or None


def failing_tests(workspace):
    """[(module, class, test, message, nopool)] from surefire reports, sorted."""
    found = []
    for root, dirs, files in os.walk(workspace):
        dirs[:] = [d for d in dirs if d not in ("node_modules", ".git")]
        base = os.path.basename(root)
        if not base.startswith("surefire-reports"):
            continue
        # <module>/target/surefire-reports*, or target/surefire-reports* for the root module
        rel = "/" + os.path.relpath(root, workspace).replace(os.sep, "/")
        if "/target/" not in rel:
            continue
        module = rel.rsplit("/target/", 1)[0].lstrip("/") or "."
        nopool = base == NOPOOL_DIR
        for name in files:
            if not (name.startswith("TEST-") and name.endswith(".xml")):
                continue
            try:
                # The reports are surefire's output from this same job, not outside input.
                # nosemgrep: python.lang.security.use-defused-xml-parse.use-defused-xml-parse
                tree = ET.parse(os.path.join(root, name))
            except ET.ParseError:
                continue
            for case in tree.iter("testcase"):
                for kind in ("failure", "error"):
                    el = case.find(kind)
                    if el is None:
                        continue
                    msg = (el.get("message") or el.get("type") or "").strip().splitlines()
                    msg = msg[0][:MAX_MESSAGE] if msg else ""
                    found.append((module, case.get("classname", ""), case.get("name", ""), msg,
                                  nopool))
                    break
    return sorted(found)


def version_id(name, base, key):
    try:
        status, data = request(base + "/projects/%d/versions.json?limit=100" % PROJECT_ID,
                               {"X-Redmine-API-Key": key})
    except (OSError, ValueError):
        return None
    if status != 200:
        return None
    for v in data.get("versions", []):
        # Redmine accepts only an open version as a Target Version.
        if v.get("name") == name and v.get("status", "open") == "open":
            return v.get("id")
    return None


def open_bug_for(branch, sha, base, key):
    """Id of an open slow-test bug already filed for this branch and commit, or None."""
    query = ("set_filter=1&project_id=%d&tracker_id=%d&f[]=status_id&op[status_id]=o"
             "&f[]=description&op[description]=~&v[description][]=%s&sort=id&limit=100"
             % (PROJECT_ID, TRACKER_ID, urllib.parse.quote("Commit: " + sha)))
    try:
        status, data = request(base + "/issues.json?" + query, {"X-Redmine-API-Key": key})
    except (OSError, ValueError):
        return None
    if status != 200:
        return None
    for issue in data.get("issues", []):
        lines = (issue.get("description") or "").splitlines()
        if (len(lines) > 1 and lines[0].startswith(HEADER)
                and lines[1].split() == ["Branch:", branch, "Commit:", sha]
                and not issue.get("status", {}).get("is_closed")):
            return issue.get("id")
    return None


def reproduce(module, cls, nopool):
    """The command that reruns one class the way this workflow ran it."""
    if module == "core":
        cmd = "./mvnw -pl core test '-Dsurefire.groups=core | slow'"
        if nopool:
            cmd += " -Dlockcycle.pool=false"
    else:
        cmd = ("./mvnw -pl %s test -Dsurefire.excludedGroups=integration,endpoints -Dgroups=slow"
               % module)
    return "%s -Dtest='%s'" % (cmd, cls)


def write_summary(msg):
    print(msg)
    summary = env("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a") as f:
            f.write(msg + "\n")


def main():
    key = env("REDMINE_API_KEY")
    base = env("REDMINE_URL", "https://issues.inetsoft.com").rstrip("/")
    branch = env("BUILD_BRANCH") or env("GITHUB_REF_NAME")
    stages = [s for s in env("SLOW_STAGES").split("|") if s]

    steps = failed_steps()
    if steps is not None and not any(s in stages for s in steps):
        print("The failed step '%s' is a setup step, not a test stage: not filing a bug."
              % steps[0])
        return 0
    steps = [s for s in steps if s in stages] if steps is not None else ["unknown"]

    tests = failing_tests(env("WORKSPACE", os.getcwd()))
    classes = sorted({c for _, c, _, _, _ in tests if c})
    if classes:
        # A pool-off failure gets its own signature: the same class failing with the pool on
        # may have another cause, so neither bug is taken for a duplicate of the other.
        signatures = sorted({("slow-cause:test-nopool:" if nopool else "slow-cause:test:") + c
                             for _, c, _, _, nopool in tests if c})
    else:
        signatures = ["slow-cause:step:" + s.replace(" ", "_") for s in steps]

    run_url = "%s/%s/actions/runs/%s" % (
        env("GITHUB_SERVER_URL", "https://github.com"), env("GITHUB_REPOSITORY"),
        env("GITHUB_RUN_ID"))
    attempt = env("GITHUB_RUN_ATTEMPT", "1")
    sha = env("BUILT_SHA") or env("GITHUB_SHA")
    version = "stylebi-%s.0" % env("VERSION_LINE") if env("VERSION_LINE") else ""
    quoted = ", ".join('"%s"' % s for s in steps)

    lines = ["%s %s" % (HEADER, run_url),
             "Branch: %s   Commit: %s" % (branch, sha),
             "%s %s" % (SIGNATURES, " ".join(signatures)),
             "",
             "The community Slow Tests workflow failed in step%s %s on %s. The commit is in "
             "the community repo (inetsoft-technology/stylebi)."
             % ("" if len(steps) == 1 else "s", quoted, branch),
             "Run attempt: %s" % attempt]
    if tests:
        lines += ["", "Failing tests:", ""]
        for module, cls, name, msg, nopool in tests[:MAX_LISTED]:
            where = " (lockcycle.pool=false)" if nopool else ""
            lines.append("* %s#%s%s: %s" % (cls, name, where, msg) if msg
                         else "* %s#%s%s" % (cls, name, where))
        if len(tests) > MAX_LISTED:
            lines.append("* ... %d more failing tests not listed" % (len(tests) - MAX_LISTED))
        lines += ["", "Reproduce from the community repo root, after "
                      "`./mvnw install -pl core -am -DskipTests`:", ""]
        seen = set()
        for module, cls, _, _, nopool in tests:
            if (module, cls, nopool) in seen:
                continue
            seen.add((module, cls, nopool))
            if len(seen) > MAX_LISTED:
                break
            lines.append("* " + reproduce(module, cls, nopool))
    else:
        lines += ["", "No test report shows a failure; see the step's log in the run."]
    vid = version_id(version, base, key) if (version and key) else None
    if version and vid is None:
        lines += ["", "Redmine has no open version named %s; Reported and Target Version "
                      "are not set." % version]

    if tests:
        cause = "%d failing test%s in %d class%s" % (
            len(tests), "" if len(tests) == 1 else "s", len(classes),
            "" if len(classes) == 1 else "es")
    else:
        cause = "no test failures reported"
    subject = ("<ai-report> Slow tests %s: %s failed (%s)"
               % (branch, " + ".join(steps), cause))[:255]

    issue = {"project_id": PROJECT_ID, "tracker_id": TRACKER_ID, "category_id": CATEGORY_ID,
             "subject": subject, "description": "\n".join(lines), "tag_list": [TAG]}
    if vid is not None:
        issue["fixed_version_id"] = vid
        issue["custom_fields"] = [{"id": REPORTED_VERSION_FIELD, "value": str(vid)}]

    if not key:
        warn("REDMINE_API_KEY is not set; no bug was filed for this failure.")
        return 1

    # The workflow runs daily whether or not the code changed, so an unchanged commit fails the
    # same way again. Add to the open bug for this branch and commit instead of filing another.
    existing = open_bug_for(branch, sha, base, key) if sha else None
    if existing is not None:
        note = ("The slow tests failed again on the same commit: %s (attempt %s), step%s %s.\n"
                "%s %s" % (run_url, attempt, "" if len(steps) == 1 else "s", quoted,
                           SIGNATURES, " ".join(signatures)))
        try:
            status, _ = request(base + "/issues/%s.json" % existing, {"X-Redmine-API-Key": key},
                                {"issue": {"notes": note}}, method="PUT")
        except (OSError, ValueError) as e:
            warn("Could not add a note to Redmine bug #%s: %s" % (existing, e))
            return 1
        if status not in (200, 204):
            warn("Redmine refused the note on bug #%s (HTTP %s)" % (existing, status))
            return 1
        write_summary("Added this run to Redmine bug #%s: %s/issues/%s"
                      % (existing, base, existing))
        return 0

    try:
        status, data = request(base + "/issues.json", {"X-Redmine-API-Key": key},
                               {"issue": issue})
        errors = " ".join(data.get("errors", [])) if status == 422 else ""
        if "Target version" in errors and "fixed_version_id" in issue:
            # The version was closed or locked after the lookup. Reported Version is a
            # required field, so only the Target Version is dropped.
            issue.pop("fixed_version_id")
            issue["description"] += ("\n\nRedmine refused %s as the Target Version; Target "
                                     "Version is not set." % version)
            status, data = request(base + "/issues.json", {"X-Redmine-API-Key": key},
                                   {"issue": issue})
    except (OSError, ValueError) as e:
        warn("Could not reach Redmine at %s: %s" % (base, e))
        return 1
    if status != 201:
        warn("Redmine refused the bug (HTTP %s): %s" % (
            status, "; ".join(data.get("errors", [])) or "no details"))
        return 1
    iid = data.get("issue", {}).get("id")
    write_summary("Filed Redmine bug #%s: %s/issues/%s" % (iid, base, iid))
    return 0


if __name__ == "__main__":
    sys.exit(main())
