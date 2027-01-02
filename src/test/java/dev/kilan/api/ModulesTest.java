package dev.kilan.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.kilan.names.Program;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ModulesTest {

    private static String offered(String source) {
        return new Interface(Program.analyse(Map.of("shop/a.kl", source))).print("shop");
    }

    private static String used(Map<String, String> sources, String module) {
        Program.Analysis program = Program.analyse(sources);
        assertEquals(List.of(), program.findings());
        return new Uses(program).print(module);
    }

    @Test
    void showsWhatOthersSeeWithItsComments() {
        assertEquals("""
            // module shop

            // Counts.
            // Twice.
            pub fn count(a: Int) -> Int

            pub record Item { price: Int }
            pub const limit = 3
            provide fn item() -> Item
            """, offered("""
            // Counts.
            // Twice.
            pub fn count(a: Int) -> Int { return a + hidden() }

            // Not this.
            fn hidden() -> Int { return 1 }

            pub record Item { price: Int }
            record Secret
            pub const limit = 3
            provide fn item() -> Item { return Item(1) }
            test counts {}
            """));
    }

    @Test
    void explainsOtherNames() {
        assertEquals("""
            // module shop

            import b { Paid as OtherPaid }
            pub record Paid
            pub fn convert(paid: OtherPaid) -> Paid
            """, new Interface(Program.analyse(Map.of("b/b.kl", "pub record Paid\npub record Open", "shop/a.kl", """
            import b { Open as OtherOpen, Paid as OtherPaid }
            pub record Paid
            record Open { other: OtherOpen }
            pub fn convert(paid: OtherPaid) -> Paid { return Paid }
            """))).print("shop"));
    }

    @Test
    void showsWhichFunctionsOfATraitHaveABody() {
        assertEquals("""
            // module shop

            pub trait Shape<T>: Equatable {
                type Unit: Equatable
                // In its unit.
                fn area(self) -> T
                fn twice(self) -> T { ... }
                default fn name(self) -> String { ... }
            }
            """, offered("""
            import skl { Equatable }

            pub trait Shape<T>: Equatable {
                type Unit: Equatable

                // In its unit.
                fn area(self) -> T
                fn twice(self) -> T { return self.area() }
                default fn name(self) -> String {
                    return "shape"
                }
            }
            """));
    }

    @Test
    void showsAnImplOnlyIfTraitAndTypeAreVisible() {
        assertEquals("""
            // module shop

            pub record Open { a: Int }

            pub trait Named {
                type Name
                fn name(self) -> Name
            }

            impl Named for Open { type Name = Int }
            """, offered("""
            pub record Open { a: Int }
            record Closed
            pub trait Named {
                type Name
                fn name(self) -> Name
            }
            trait Private {}
            impl Named for Open {
                type Name = Int
                fn name(self) -> Int { return self.a }
            }
            impl Named for Closed {
                type Name = Int
                fn name(self) -> Int { return 1 }
            }
            impl Private for Open {}
            """));
    }

    @Test
    void showsWhatTheHiddenFieldsOfAnOpaqueRecordDecide() {
        assertEquals("""
            // module shop

            pub opaque record Plain
            // Equatable, Hashable, ThreadSafe, Value

            pub opaque record Account
            // Equatable, Hashable

            pub opaque record Callback

            pub opaque record Box<T>
            // Equatable, Hashable, ThreadSafe, Value if T is

            pub opaque record Cell<A, B>
            // Equatable, Hashable

            pub opaque record Own
            // ThreadSafe, Value

            impl Equatable for Own
            """, offered("""
            import skl { Equatable, Ref }

            pub opaque record Plain { a: Int }
            pub opaque record Account { balance: Ref<Int> }
            pub opaque record Callback { f: fn() }
            pub opaque record Box<T> { content: T }
            pub opaque record Cell<A, B> { a: Ref<A>, b: Ref<B> }
            pub opaque record Own { a: Int }
            impl Equatable for Own { fn equals(self, other: Self) -> Bool { return self.a == other.a } }
            """));
    }

    @Test
    void worksWhileSomethingIsWrong() {
        Program.Analysis program = Program.analyse(Map.of("shop/a.kl", "pub fn f() -> Int { return true }\nfn ("));
        assertTrue(!program.findings().isEmpty());
        assertEquals("// module shop\n\npub fn f() -> Int\n", new Interface(program).print("shop"));
    }

    @Test
    void separatesModulesAndKnowsTheLibrary() {
        Interface all = new Interface(Program.analyse(Map.of("main.kl", "pub record A", "b/b.kl", "pub record B", "c/c.kl", "record C")));
        assertEquals("// module of the root directory\n\npub record A\n\n// module b\n\npub record B\n", all.print(null));
        assertEquals("", all.print("c"));
        assertNull(all.print("d"));
        assertTrue(all.print("skl.concurrent").contains("pub opaque record Shared<T>\n"));
    }

    @Test
    void listsWhatAModuleUsesAndWhereErrorsLeaveIt() {
        Map<String, String> sources = Map.of(
            "store/store.kl", """
                pub enum StoreError { Full }

                // Keeps it.
                pub fn save(value: Int) raises StoreError { if value > 9 { raise Full } }
                pub fn unused() {}
                """,
            "shop/shop.kl", """
                import store { StoreError, save }

                fn buy(price: Int) raises StoreError {
                    save(price)
                    save(1) catch _error => own()
                    own()
                }

                fn own() {}
                """);
        assertEquals("""
            // used by shop from store

            pub enum StoreError { Full }

            // Keeps it.
            pub fn save(value: Int) raises StoreError

            // errors that leave a function of shop

            // shop/shop.kl:4:5: 'save' raises StoreError
            """, used(sources, "shop"));
    }
}
