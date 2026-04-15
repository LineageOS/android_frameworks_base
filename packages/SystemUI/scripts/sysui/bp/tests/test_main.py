import unittest

from . import test_parser
from . import test_writer

def load_tests(loader, tests, pattern):
    suite = unittest.TestSuite()
    suite.addTests(loader.loadTestsFromModule(test_parser))
    suite.addTests(loader.loadTestsFromModule(test_writer))
    return suite

if __name__ == "__main__":
    unittest.main()
