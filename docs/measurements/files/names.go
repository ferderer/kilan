package main
import ("fmt";"os";"path/filepath";"unicode/utf8")
func main(){ e,_:=os.ReadDir("names"); n:=e[0].Name(); _,err:=os.Stat("names/"+n); fmt.Printf("go %q utf8 %v exists %v\n",n,utf8.ValidString(n),err==nil)
 b,_:=os.ReadFile("bad.txt"); fmt.Println("go string from invalid UTF-8:",utf8.ValidString(string(b)),"join",filepath.Join("/data","/etc/passwd"),filepath.Join("/data","../etc"))
 r,_:=os.OpenRoot("names"); _,err=r.Open("../bad.txt"); fmt.Println("go os.Root:",err) }
