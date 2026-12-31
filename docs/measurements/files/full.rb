begin; File.open("/dev/full","w"){|f| f.write("0123456789")}; puts "ruby: silent"; rescue => e; puts "ruby: #{e}"; end
puts "ruby invalid: #{File.read('/tmp/io/bad.txt').valid_encoding?} join #{File.join('/data','/etc/passwd')}"
