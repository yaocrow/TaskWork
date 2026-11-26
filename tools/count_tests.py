import glob
import xml.etree.ElementTree as ET

total = 0
fail = 0
rows = []
for f in glob.glob("app/build/test-results/testDebugUnitTest/*.xml"):
    t = ET.parse(f).getroot()
    n = int(t.get("tests", 0))
    total += n
    fail += int(t.get("failures", 0))
    rows.append((t.get("name").split(".")[-1], n))

for name, n in sorted(rows):
    print("  %-24s %3d" % (name, n))
print("TOTAL %d tests, failures=%d" % (total, fail))
