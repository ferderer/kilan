"""Writes a file with the given number of rows: python3 large.py 100000 > large.csv"""
import sys

print("id;name;city;extra")
for i in range(int(sys.argv[1])):
    print(f'{i};"Name {i}";City {i % 50};something else here {i}')
