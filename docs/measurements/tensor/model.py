"""Writes a neural network with three layers and prints what ONNX Runtime calculates with it in Python. Usage: model.py <file>"""
import sys

import numpy
import onnx
import onnxruntime
from onnx import TensorProto, helper, numpy_helper

random = numpy.random.default_rng(7)
sizes, nodes, weights, last = [784, 2048, 2048, 10], [], [], "image"
for layer in range(3):
    weights.append(numpy_helper.from_array((random.standard_normal(sizes[layer:layer + 2]) * 0.03).astype(numpy.float32), f"weights{layer}"))
    weights.append(numpy_helper.from_array((random.standard_normal(sizes[layer + 1]) * 0.1).astype(numpy.float32), f"offsets{layer}"))
    nodes.append(helper.make_node("Gemm", [last, f"weights{layer}", f"offsets{layer}"], [f"sum{layer}"]))
    last = f"sum{layer}"
    if layer < 2:
        nodes.append(helper.make_node("Relu", [last], [f"active{layer}"]))
        last = f"active{layer}"
nodes.append(helper.make_node("Softmax", [last], ["probabilities"]))
graph = helper.make_graph(nodes, "digits", [helper.make_tensor_value_info("image", TensorProto.FLOAT, [None, 784])],
                          [helper.make_tensor_value_info("probabilities", TensorProto.FLOAT, [None, 10])], weights)
onnx.save(helper.make_model(graph, opset_imports=[helper.make_opsetid("", 17)], ir_version=8), sys.argv[1])
image = numpy.array([[(index * 7 % 256) / 255 for index in range(784)]], dtype=numpy.float32)
for index, value in enumerate(onnxruntime.InferenceSession(sys.argv[1]).run(None, {"image": image})[0][0]):
    print(f"{index}: {float(value)}")
