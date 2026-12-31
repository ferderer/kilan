package main
import ("bufio";"fmt";"os")
func w() error { f,err:=os.OpenFile("/dev/full",os.O_WRONLY,0); if err!=nil {return err}; defer f.Close(); b:=bufio.NewWriter(f); defer b.Flush(); _,err=b.WriteString("0123456789"); return err }
func main(){ fmt.Println("go, defer Flush/Close:", w()) }
