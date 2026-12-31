import com.fasterxml.jackson.dataformat.csv.*;
class R{public static class D{public long id;public String name;public String city;public int age;public String toString(){return id+"|"+name+"|"+city+"|"+age;}}
static void go(String s){try{var it=new CsvMapper().readerFor(D.class).with(CsvSchema.emptySchema().withHeader()).readValues(s);System.out.println("  "+it.readAll());}catch(Exception e){System.out.println("  ERR "+e.getMessage().replace("\n"," "));}}
public static void main(String[] a){System.out.println("missing columns");go("id,name\n1,Ann\n");System.out.println("extra");go("id,name,city,age,phone\n1,Ann,Rome,5,5\n");System.out.println("empty int");go("id,name,city,age\n1,Ann,Rome,\n");System.out.println("wrong");go("id,name,city,age\n1,Ann,Rome,5\n2,Bob,Oslo,x\n");}}
