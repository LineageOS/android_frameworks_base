import unittest

from . import test_create

def load_tests(loader, tests, pattern):
    suite = unittest.TestSuite()
    suite.addTests(loader.loadTestsFromModule(test_create))
    return suite

if __name__ == "__main__":
    unittest.main()
