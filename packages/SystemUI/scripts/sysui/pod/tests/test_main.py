import unittest

from . import test_create
from . import test_lint_rules

def load_tests(loader, tests, pattern):
    suite = unittest.TestSuite()
    suite.addTests(loader.loadTestsFromModule(test_create))
    suite.addTests(loader.loadTestsFromModule(test_lint_rules))
    return suite

if __name__ == "__main__":
    unittest.main()
