@echo on
cls

jpackage --input target --name PDFRename --main-jar pdfrename-1.0.jar --main-class Main --type app-image
copy config.ini pdfrename
dir pdfrename

pause