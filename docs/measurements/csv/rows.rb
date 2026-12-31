require 'csv'
Dir['in/*'].sort.each{|f| r=begin; CSV.read(f,headers:true).map(&:to_a).inspect; rescue => e; "ERR #{e.message}"; end; puts "#{f[3..-5]} #{r}"}
