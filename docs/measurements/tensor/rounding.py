"""Does calculating with 64 bits and rounding to 32 bits give the same as calculating with 32 bits?"""
import numpy

random, count = numpy.random.default_rng(1), 20_000_000
for name in ["add", "subtract", "multiply", "divide", "sqrt"]:
    function = getattr(numpy, name)
    values = [random.integers(0, 2 ** 32, count, dtype=numpy.uint32).view(numpy.float32) for _ in range(1 if name == "sqrt" else 2)]
    with numpy.errstate(all="ignore"):
        direct = function(*values)
        rounded = function(*(value.astype(numpy.float64) for value in values)).astype(numpy.float32)
    print(name, "different results:", int(numpy.sum((direct != rounded) & ~(numpy.isnan(direct) & numpy.isnan(rounded)))), "of", count)
