"""What the user reads when a model did not answer (app/src/main/python-app/faults.py), on a PC, from the answers the
companies document. No request leaves this machine.

  python tools/test_faults.py

Exit 0 only when every test passes; 1 when one fails or none ran."""

import os
import sys
import unittest

sys.path.insert(0, os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "app", "src", "main", "python-app"))
sys.dont_write_bytecode = True
import faults  # noqa: E402

CREDIT = "Your {0} account has no credit left, or it reached its spending limit. Add credit on {0}'s website, or use another model."
KEY = "{0} does not accept your API key. Check the key in Settings, or make a new one on {0}'s website."
MANY = "{0} got too many requests from your account. Wait a minute and send the message again."
DOWN = "{0} has a problem now. This is not your phone. Try again in a few minutes."
AWAY = "The phone could not reach {0}. Check the phone's network."


class Told(unittest.TestCase):
    def says(self, want, *texts):
        for text in texts:
            with self.subTest(text):
                self.assertEqual(want, " ".join(faults.told(text)))

    def test_no_credit(self):
        self.says(CREDIT.format("OpenAI"), *(f'openai answered 429: {{"error": {{"message": "You exceeded your current quota", "type": "{t}", "code": "{c}"}}}}'
            for t, c in (("insufficient_quota", "insufficient_quota"), ("insufficient_quota", "credit_balance_exhausted"), ("x", "organization_spend_limit_exceeded"),
                         ("x", "project_spend_limit_exceeded"), ("x", "api_key_spend_limit_exceeded"), ("x", "organization_usage_limit_exceeded"))))
        self.says(CREDIT.format("Claude"),
            'anthropic answered 400: {"type":"error","error":{"type":"invalid_request_error","message":"Your credit balance is too low to access the Anthropic API."}}',
            'anthropic answered 402: {"type":"error","error":{"type":"billing_error","message":"Check your payment."}}',
            'anthropic answered 429: {"type":"error","error":{"type":"rate_limit_error","message":"You have reached your API usage limits: ...","details":{"error_code":"enforced_spend_limit_reached"}}}')
        self.says(CREDIT.format("Gemini"), 'gemini answered 402: {"error":{"code":402,"message":"Prepay credits are depleted."}}')

    def test_a_refused_key(self):
        self.says(KEY.format("OpenAI"), 'openai answered 401: {"error":{"message":"Incorrect API key provided: sk-1."}}')
        self.says(KEY.format("Claude"), 'anthropic answered 401: {"error":{"type":"authentication_error","message":"invalid x-api-key"}}')
        self.says(KEY.format("Gemini"), 'gemini answered 400: {"error":{"code":400,"message":"API key not valid. Please pass a valid API key.","status":"INVALID_ARGUMENT"}}')
        self.says(KEY.format("Grok"), 'xai answered 400: {"code":"Client specified an invalid argument","error":"Incorrect API key provided: xx."}')

    def test_too_many_and_a_server_that_is_down(self):
        self.says(MANY.format("OpenAI"), 'openai answered 429: {"error":{"message":"Rate limit reached for requests","code":"rate_limit_exceeded"}}')
        self.says(MANY.format("Gemini"), 'gemini answered 429: {"error":{"code":429,"message":"You exceeded your current quota","status":"RESOURCE_EXHAUSTED"}}')
        self.says(DOWN.format("Claude"), "anthropic answered 529: {}", "anthropic answered 500: <html>")
        self.says(DOWN.format("Your server"), "own answered 503: ")

    def test_no_network(self):
        self.says(AWAY.format("OpenAI"), "openai cannot be reached at https://api.openai.com/v1: [Errno 7] No address associated with hostname")
        self.says(AWAY.format("ChatGPT"), "chatgpt cannot be reached at https://api.openai.com/v1: timed out")

    def test_the_users_own_server_keeps_its_reason(self):
        text = "own cannot be reached at https://127.0.0.1:8443/v1: The certificate changed since you trusted it."
        self.assertEqual("Your server cannot be reached: The certificate changed since you trusted it.", faults.told(text)[0])
        self.says('Your server could not answer. Its reason: no such "model"', 'own answered 404: {"error":{"message":"no such \\"model\\""}}')
        self.says("Your server could not answer. Its reason: go away", "own answered 401: go away")

    def test_no_rule_no_guess(self):
        self.says("OpenAI could not answer. Its reason: The model x does not exist", 'openai answered 404: {"error":{"message":"The model x does not exist"}}')
        self.says("OpenAI could not answer. Its reason: a long sentence that was cu", 'openai answered 400: {"error":{"message":"a long sentence that was cu')
        self.says("Grok could not answer. Its reason: error 403", "xai answered 403: <html><body>no</body></html>", "xai answered 403: ", 'xai answered 403: {"a":1}')
        self.says("Claude could not answer. Its reason: the model declined to answer", "anthropic: the model declined to answer")
        self.says("Gemini could not answer. Its reason: SAFETY", "gemini turned the request down: SAFETY")
        self.says("ChatGPT could not answer. Its reason: sign in again", 'chatgpt answered 401: {"error":{"message":"sign in again"}}')

    def test_other_texts_stay(self):
        for text in ("No model is set. Run /model to choose one.", "Interrupted", "This address starts with http://. It needs https://.",
                     "Your ChatGPT plan is full.", "ValueError: openai answered 401: x"):
            self.assertIsNone(faults.told(text), text)

    def test_what_another_try_cannot_help(self):
        self.assertTrue(faults.broke('openai answered 429: {"error":{"code":"insufficient_quota"}}'))
        for text in ('openai answered 429: {"error":{"code":"rate_limit_exceeded"}}', 'gemini answered 429: {"message":"You exceeded your current quota"}', "xai answered 500: "):
            self.assertFalse(faults.broke(text), text)


if __name__ == "__main__":
    ran = unittest.main(exit=False).result
    sys.exit(0 if ran.testsRun and ran.wasSuccessful() else 1)
