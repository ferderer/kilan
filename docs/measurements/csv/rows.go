package main
import("encoding/csv";"fmt";"os";"path/filepath")
func main(){fs,_:=filepath.Glob("in/*");for _,f:=range fs{h,_:=os.Open(f);r,e:=csv.NewReader(h).ReadAll();fmt.Printf("%s %q %v\n",f[3:len(f)-4],r,e)}}
