@echo on
cls

jpackage --input target --name PDFRename --main-jar pdfrename-1.0.jar --main-class Main --type app-image
del pdfrename.exe
move target\\pdfrename.exe .
dir *.exe

pause