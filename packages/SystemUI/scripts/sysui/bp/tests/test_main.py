import unittest

from . import test_parser
from . import test_writer
from . import test_composer

def load_tests(loader, tests, pattern):
    suite = unittest.TestSuite()
    suite.addTests(loader.loadTestsFromModule(test_parser))
    suite.addTests(loader.loadTestsFromModule(test_writer))
    suite.addTests(loader.loadTestsFromModule(test_composer))
    return suite

if __name__ == "__main__":
    unittest.main()
