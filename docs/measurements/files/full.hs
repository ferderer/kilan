import System.IO
main = withFile "/dev/full" WriteMode (\h -> hPutStr h "0123456789") >> putStrLn "haskell: silent"
