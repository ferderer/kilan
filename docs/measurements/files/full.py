try:
    with open("/dev/full","w") as f: f.write("0123456789")
    print("python: silent")
except OSError as e: print("python:",e)
