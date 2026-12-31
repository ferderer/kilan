let () = try let c=open_out "/dev/full" in output_string c "0123456789"; close_out_noerr c; print_endline "ocaml close_out_noerr: silent" with Sys_error e -> print_endline ("ocaml: "^e)
let () = try Out_channel.with_open_text "/dev/full" (fun c -> output_string c "0123456789"); print_endline "ocaml with_open: silent" with Sys_error e -> print_endline ("ocaml with_open: "^e)
