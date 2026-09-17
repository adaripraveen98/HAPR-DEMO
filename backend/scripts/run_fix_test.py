import json
import urllib.request

url = "http://127.0.0.1:8081/api/v1/fix"
payload = {
    "code": "def print_list_items(my_list):\n    # Bug 2: Off-by-one error in range\n    for i in range(len(my_list) + 1):\n        print(my_list[i])\n\n# Bug 3: Variable not defined\nprint(\"Sum of numbers:\", total)\n\n# Bug 4: Type mismatch\ndef divide_numbers(a, b):\n    return a / b\n\nprint(divide_numbers(\"10\", 2))\n",
    "language": "python",
    "errorMessage": "",
    "intent": "Fix the bugs and make the functions safe and correct.",
}

data = json.dumps(payload).encode("utf-8")
req = urllib.request.Request(url, data=data, headers={"Content-Type": "application/json"}, method="POST")

try:
    with urllib.request.urlopen(req, timeout=120) as resp:
        body = resp.read().decode("utf-8")
        print("STATUS", resp.status)
        print(body)
except urllib.error.HTTPError as e:
    print("HTTP ERROR", e.code)
    try:
        print(e.read().decode("utf-8"))
    except Exception:
        pass
except Exception as e:
    print("ERROR", e)
