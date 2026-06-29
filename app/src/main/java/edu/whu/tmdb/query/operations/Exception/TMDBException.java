package edu.whu.tmdb.query.operations.Exception;

public class TMDBException extends Exception{
    private String name = "";   // 针对表名/属性名不存在的error
    private int id = -1;        // 针对表id/属性id不存在的error
    private int error = -1;     // error类型编号
    private String type = "";   // 针对where表达式中类型不支持的error

    // 使用super方法显示调用父类构造函数
    public TMDBException(int error, String nameOrType) {
        super(nameOrType);
        switch (error) {
            case ErrorList.TYPE_IS_NOT_SUPPORTED:
                this.type = nameOrType;
                break;
            default:
                this.name = nameOrType;
        }
        this.error = error;
    }

    public TMDBException(int error, int id) {
        // super("class with ID: " + id + " doesn't exist!");
        this.id = id;
        this.error = error;
    }

    public TMDBException(int error) {
        super("syntax error");
        this.error = error;
    }

    public TMDBException() {}

    /**
     * 返回与 printError() 相同格式的错误信息字符串。
     */
    public String getErrorMessage() {
        switch (error) {
            case ErrorList.TABLE_ALREADY_EXISTS:
                return "table " + name + " already exists";
            case ErrorList.CLASS_NAME_DOES_NOT_EXIST:
                return "class named " + name + " does not exist";
            case ErrorList.CLASS_ID_DOES_NOT_EXIST:
                return "class with ID: " + id + " does not exist";
            case ErrorList.COLUMN_NAME_DOES_NOT_EXIST:
                return "column named " + name + " does not exist";
            case ErrorList.COLUMN_ID_DOES_NOT_EXIST:
                return "column with ID: " + id + " does not exist";
            case ErrorList.MISSING_FROM_CLAUSE:
                return "SELECT SYNTAX ERROR: missing FROM-clause entry";
            case ErrorList.TYPE_IS_NOT_SUPPORTED:
                return "type: " + type + " is not supported";
            case ErrorList.TYPE_DOES_NOT_MATCH:
                return "type does not match";
            case ErrorList.DUPLICATE_COLUMN_NAME:
                return "duplicate column name " + name;
            case ErrorList.INTO_NOT_ALLOWED_FOR_STRICT_DEPUTY:
                return "INTO is not allowed for strict deputy class " + name;
            case ErrorList.DEPUTY_NOT_FOUND_FOR_CLASS:
                return "class " + name + " is not a non-strict deputy of the source class";
            default:
                return "ERROR";
        }
    }

    public void printError(){
        switch (error) {
            case ErrorList.TABLE_ALREADY_EXISTS:
                System.out.println("table " + name + " already exists"); break;
            case ErrorList.CLASS_NAME_DOES_NOT_EXIST:
            if (!"exist".equals(name)) {
                System.out.println("class named " + name + " does not exist");
            }break;
            case ErrorList.CLASS_ID_DOES_NOT_EXIST:
                System.out.println("class with ID: " + id + " does not exist"); break;
            case ErrorList.COLUMN_NAME_DOES_NOT_EXIST:
                System.out.println("column named " + name + " does not exist"); break;
            case ErrorList.COLUMN_ID_DOES_NOT_EXIST:
                System.out.println("column with ID: " + id + " does not exist"); break;
            case ErrorList.MISSING_FROM_CLAUSE:
                System.out.println("SELECT SYNTAX ERROR: missing FROM-clause entry"); break;
            case ErrorList.TYPE_IS_NOT_SUPPORTED:
                System.out.println("type: " + type + " is not supported"); break;
            case ErrorList.TYPE_DOES_NOT_MATCH:
                System.out.println("type does not match"); break;
            case ErrorList.DUPLICATE_COLUMN_NAME:
                System.out.println("duplicate column name " + name); break;
            case ErrorList.INTO_NOT_ALLOWED_FOR_STRICT_DEPUTY:
                System.out.println("INTO is not allowed for strict deputy class " + name); break;
            case ErrorList.DEPUTY_NOT_FOUND_FOR_CLASS:
                System.out.println("class " + name + " is not a non-strict deputy of the source class"); break;
            default:
                System.out.println("ERROR"); break;
        }
    }

}
